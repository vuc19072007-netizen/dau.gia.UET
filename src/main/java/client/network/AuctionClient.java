package client.network;

import java.io.EOFException;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.math.BigDecimal;
import java.net.Socket;
import java.net.SocketException;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import common.network.MessageType;
import common.network.NetworkMessage;
import common.network.payload.*;

/**
 * Socket Client kết nối với AuctionServer.
 * Quản lý luồng gửi yêu cầu đồng bộ/bất đồng bộ và nhận sự kiện phát sóng Realtime từ Server.
 *
 * Áp dụng kiến trúc đa luồng:
 * - 1 Luồng nền (Listener Thread) liên tục đọc các gói tin NetworkMessage từ ObjectInputStream.
 * - Nếu là gói Response (LOGIN_RESPONSE, ACTION_SUCCESS, ACTION_FAILED): hoàn thành CompletableFuture
 *   của request đang chờ tương ứng.
 * - Nếu là gói Broadcast (NEW_BID_NOTIFICATION, AUCTION_CLOSED_NOTIFICATION): kích hoạt callback
 *   cho danh sách AuctionEventListener (Observer Pattern phía Client).
 */
// [TIEU CHI 9 - Client-Server] Phía CLIENT của kết nối socket: gửi yêu cầu, nhận phản hồi và broadcast.
public class AuctionClient {
    private static final Logger LOGGER = Logger.getLogger(AuctionClient.class.getName());

    private final String host;
    private final int port;

    private Socket socket;
    private ObjectOutputStream out;
    private ObjectInputStream in;

    private volatile boolean connected = false;
    private final Object writeLock = new Object();

    private Thread listenerThread;
    private final List<AuctionEventListener> listeners = new CopyOnWriteArrayList<>();
    private final Queue<CompletableFuture<NetworkMessage>> pendingResponseQueue = new ConcurrentLinkedQueue<>();

    // Tài khoản đang đăng nhập (không có mật khẩu).
    private volatile UserDTO currentUser;
    // Gọi khi kết nối bị đóng (server tắt, mất mạng, hoặc chính client ngắt).
    private volatile Runnable onDisconnected;

    // Constructor: chỉ nhớ host/port, CHƯA kết nối. Ai gọi: ClientSession.connect() (mỗi lần kết nối lại tạo client mới).
    public AuctionClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    /**
     * Mở kết nối Socket tới Server và bắt đầu luồng lắng nghe.
     */
    // Ai gọi: ClientSession.connect() khi bấm Đăng nhập/Đăng ký (trên luồng nền "client-requests"). Gọi lại khi đã nối thì bỏ qua.
    public synchronized void connect() throws IOException {
        if (connected) {
            return;
        }

        // [TIEU CHI 9 - Client-Server] Kết nối tới server theo host (IP) và port.
        socket = new Socket(host, port);

        // Khởi tạo ObjectOutputStream trước, flush rồi mới tạo ObjectInputStream
        out = new ObjectOutputStream(socket.getOutputStream());
        out.flush();
        in = new ObjectInputStream(socket.getInputStream());

        connected = true;

        // [TIEU CHI 7 - Đồng thời] Luồng nền 'client-network-listener' đọc mọi gói tin từ server.
        // [TIEU CHI 8 - Realtime] Nhờ luồng này client nhận được broadcast bất cứ lúc nào.
        listenerThread = new Thread(this::listenForServerMessages, "client-network-listener");
        listenerThread.setDaemon(true);
        listenerThread.start();

        LOGGER.info(() -> "Đã kết nối thành công tới AuctionServer tại " + host + ":" + port);
    }

    /**
     * Vòng lặp đọc các gói tin nhận từ Server.
     */
    // Chạy trên luồng "client-network-listener" (tạo trong connect()) cho tới khi mất kết nối, rồi gọi disconnect().
    private void listenForServerMessages() {
        while (connected && !socket.isClosed()) {
            try {
                Object received = in.readObject();

                if (received instanceof NetworkMessage message) {
                    if (message.getType() != null && message.getType().isBroadcast()) {
                        handleBroadcast(message);
                    } else {
                        // Là gói Response trả lời cho một Request gửi trước đó
                        CompletableFuture<NetworkMessage> future = pendingResponseQueue.poll();
                        if (future != null) {
                            future.complete(message);
                        } else {
                            LOGGER.info("Nhận được Response không có future chờ: " + message);
                        }
                    }
                }
            } catch (EOFException | SocketException e) {
                if (connected) {
                    LOGGER.info("Mất kết nối tới Server.");
                }
                break;
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, "Lỗi đọc gói tin từ Server: " + e.getMessage(), e);
            }
        }
        disconnect();
    }

    // [TIEU CHI 8 - Realtime] Chuyển broadcast tới các màn hình đang nghe.
    // [TIEU CHI 3 - Design Pattern] OBSERVER phía client: gọi AuctionEventListener.
    // Ai gọi: listenForServerMessages() khi gói tin có type.isBroadcast(). Gọi listener trên luồng mạng -> listener phải tự Platform.runLater.
    private void handleBroadcast(NetworkMessage message) {
        MessageType type = message.getType();
        Object payload = message.getPayload();

        for (AuctionEventListener listener : listeners) {
            try {
                if (type == MessageType.NEW_BID_NOTIFICATION && payload instanceof BidNotificationPayload bidPayload) {
                    listener.onNewBid(bidPayload);
                } else if (type == MessageType.AUCTION_CLOSED_NOTIFICATION
                        && payload instanceof AuctionClosedNotificationPayload closedPayload) {
                    listener.onAuctionClosed(closedPayload);
                } else if (type == MessageType.AUCTION_UPDATED_NOTIFICATION
                        && payload instanceof AuctionDTO auctionPayload) {
                    listener.onAuctionUpdated(auctionPayload);
                }
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, "Lỗi xử lý sự kiện broadcast trong listener", e);
            }
        }
    }

    /**
     * Gửi yêu cầu lên Server và đợi phản hồi đồng bộ trong thời gian giới hạn.
     */
    // [TIEU CHI 9 - Client-Server] Gửi yêu cầu và chờ phản hồi (tối đa 5 giây).
    // [TIEU CHI 7 - Đồng thời] Ghi trong synchronized(writeLock); chờ bằng CompletableFuture.
    // Ai gọi: mọi hàm nghiệp vụ bên dưới (qua request()/sendRequest(req)). Phản hồi đến theo THỨ TỰ gửi nên dùng hàng đợi future FIFO.
    public NetworkMessage sendRequest(NetworkMessage request, long timeoutSeconds) throws Exception {
        if (!connected || socket.isClosed()) {
            throw new IOException("Client chưa kết nối tới Server");
        }

        CompletableFuture<NetworkMessage> future = new CompletableFuture<>();

        synchronized (writeLock) {
            pendingResponseQueue.add(future);
            out.writeObject(request);
            out.flush();
            out.reset();
        }

        try {
            return future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (Exception e) {
            pendingResponseQueue.remove(future);
            throw e;
        }
    }

    // sendRequest(request) - bản rút gọn, chờ tối đa 5 giây.
    public NetworkMessage sendRequest(NetworkMessage request) throws Exception {
        return sendRequest(request, 5);
    }

    // ==========================================
    // Các phương thức nghiệp vụ tiện lợi
    // ==========================================

    /**
     * Đăng nhập vào hệ thống.
     */
    // Ai gọi: các test (AuctionClientTest...). Giao diện dùng loginRequest() để lấy được câu báo lỗi.
    public boolean login(String phoneNumber, String password) throws Exception {
        return loginRequest(phoneNumber, password).isSuccess();
    }

    /**
     * Đăng nhập và trả nguyên phản hồi, để giao diện hiển thị lý do khi thất bại
     * (sai mật khẩu, tài khoản bị khóa...).
     */
    // Ai gọi: LoginController.login() (nút "Đăng nhập") -> LOGIN_REQUEST -> ClientHandler.handleLogin. Thành công thì nhớ currentUser.
    public NetworkMessage loginRequest(String phoneNumber, String password) throws Exception {
        LoginRequestPayload payload = new LoginRequestPayload(phoneNumber, password);
        NetworkMessage req = NetworkMessage.createRequest(MessageType.LOGIN_REQUEST, payload);
        NetworkMessage res = sendRequest(req);

        if (res.isSuccess() && res.getPayload() instanceof UserDTO user) {
            this.currentUser = user;
        }
        return res;
    }

    /**
     * Đăng xuất khỏi phiên làm việc hiện tại.
     */
    // Ai gọi: BaseController.logout() (nút "Đăng xuất") -> LOGOUT_REQUEST -> ClientHandler.handleLogout. Thành công thì xóa currentUser.
    public NetworkMessage logout() throws Exception {
        NetworkMessage req = NetworkMessage.createRequest(MessageType.LOGOUT_REQUEST, null);
        NetworkMessage res = sendRequest(req);
        if (res.isSuccess()) {
            this.currentUser = null;
        }
        return res;
    }

    /**
     * Đăng ký tài khoản mới.
     */
    // Ai gọi: RegisterController.register() (nút "Đăng ký") -> REGISTER_REQUEST -> ClientHandler.handleRegister.
    public NetworkMessage register(String name, String phone, String password, String address, String role)
            throws Exception {
        RegisterRequestPayload payload = new RegisterRequestPayload(name, phone, password, address, role);
        NetworkMessage req = NetworkMessage.createRequest(MessageType.REGISTER_REQUEST, payload);
        return sendRequest(req);
    }

    /**
     * Lấy danh sách các phiên đấu giá từ Server.
     */
    // Ai gọi: AuctionListController.reload(), SellerDashboardController.reloadAll(), AdminController.reload() -> GET_AUCTIONS_REQUEST -> handleGetAuctions.
    @SuppressWarnings("unchecked")
    public List<AuctionDTO> getAuctions() throws Exception {
        NetworkMessage req = NetworkMessage.createRequest(MessageType.GET_AUCTIONS_REQUEST, null);
        NetworkMessage res = sendRequest(req);

        if (res.isSuccess() && res.getPayload() instanceof List<?>) {
            return (List<AuctionDTO>) res.getPayload();
        }
        return List.of();
    }

    /**
     * Đặt giá vào một phiên đấu giá.
     */
    // Ai gọi: LiveAuctionController.placeBid() (nút "Đặt giá") -> PLACE_BID_REQUEST -> ClientHandler.handlePlaceBid -> Auction.placeBid.
    public NetworkMessage placeBid(String auctionId, String bidderId, BigDecimal amount) throws Exception {
        PlaceBidRequestPayload payload = new PlaceBidRequestPayload(auctionId, bidderId, amount);
        NetworkMessage req = NetworkMessage.createRequest(MessageType.PLACE_BID_REQUEST, payload);
        return sendRequest(req);
    }

    /**
     * Tạo một phiên đấu giá mới (Seller/Admin).
     */
    // Ai gọi: SellerDashboardController.createAuction() (nút "Tạo phiên") -> CREATE_AUCTION_REQUEST -> handleCreateAuction -> AuctionManager.createAuction.
    public NetworkMessage createAuction(CreateAuctionRequestPayload payload) throws Exception {
        NetworkMessage req = NetworkMessage.createRequest(MessageType.CREATE_AUCTION_REQUEST, payload);
        return sendRequest(req);
    }

    /**
     * Thanh toán phiên đấu giá đã thắng (dành cho Bidder).
     */
    // Ai gọi: LiveAuctionController.pay() (nút "Thanh toán") -> PAY_AUCTION_REQUEST -> ClientHandler.handlePayAuction -> Auction.payAuction.
    public NetworkMessage payAuction(String auctionId) throws Exception {
        NetworkMessage req = NetworkMessage.createRequest(MessageType.PAY_AUCTION_REQUEST, auctionId);
        return sendRequest(req);
    }

    /**
     * Hủy phiên đấu giá và hoàn tiền (dành cho Seller/Admin).
     */
    // Ai gọi: nút "Hủy phiên" ở LiveAuctionController / SellerDashboardController / AdminController -> CANCEL_AUCTION_REQUEST -> handleCancelAuction.
    public NetworkMessage cancelAuction(String auctionId) throws Exception {
        NetworkMessage req = NetworkMessage.createRequest(MessageType.CANCEL_AUCTION_REQUEST, auctionId);
        return sendRequest(req);
    }

    /**
     * Lấy chi tiết một phiên kèm lịch sử đặt giá.
     */
    // Ai gọi: LiveAuctionController.loadDetail() -> GET_AUCTION_DETAIL_REQUEST -> handleGetAuctionDetail.
    public NetworkMessage getAuctionDetail(String auctionId) throws Exception {
        return request(MessageType.GET_AUCTION_DETAIL_REQUEST, auctionId);
    }

    /**
     * Lấy lại thông tin tài khoản (số dư mới nhất) và cập nhật currentUser.
     */
    // Ai gọi: refreshProfile() của LiveAuctionController/AuctionListController, SellerDashboardController.reloadAll() -> GET_PROFILE_REQUEST -> handleGetProfile.
    public NetworkMessage refreshProfile() throws Exception {
        return updateUserFrom(request(MessageType.GET_PROFILE_REQUEST, null));
    }

    /**
     * Nạp tiền vào ví (Bidder).
     */
    // Ai gọi: AuctionListController.deposit() (nút "Nạp tiền") -> DEPOSIT_REQUEST -> handleDeposit -> Bidder.deposit.
    public NetworkMessage deposit(BigDecimal amount) throws Exception {
        return updateUserFrom(request(MessageType.DEPOSIT_REQUEST, amount));
    }

    /**
     * Bật hoặc thay cấu hình đấu giá tự động.
     */
    // Ai gọi: LiveAuctionController.enableAutoBid() (nút "Bật tự động") -> SET_AUTO_BID_REQUEST -> handleSetAutoBid -> Auction.registerAutoBid.
    public NetworkMessage setAutoBid(String auctionId, BigDecimal maxBid, BigDecimal increment) throws Exception {
        return request(MessageType.SET_AUTO_BID_REQUEST, new AutoBidRequestPayload(auctionId, maxBid, increment));
    }

    // cancelAutoBid() - Ai gọi: LiveAuctionController.disableAutoBid() (nút "Tắt") -> CANCEL_AUTO_BID_REQUEST -> handleCancelAutoBid -> Auction.cancelAutoBid.
    public NetworkMessage cancelAutoBid(String auctionId) throws Exception {
        return request(MessageType.CANCEL_AUTO_BID_REQUEST, auctionId);
    }

    /**
     * Danh sách sản phẩm của Seller đang đăng nhập.
     */
    // Ai gọi: SellerDashboardController.reloadAll() -> GET_MY_ITEMS_REQUEST -> handleGetMyItems. Lỗi thì ném ngoại lệ (failIfError).
    @SuppressWarnings("unchecked")
    public List<ItemDTO> getMyItems() throws Exception {
        NetworkMessage res = request(MessageType.GET_MY_ITEMS_REQUEST, null);
        failIfError(res);
        return (List<ItemDTO>) res.getPayload();
    }

    // addItem() - Ai gọi: SellerDashboardController.saveItem() khi chưa chọn sản phẩm -> ADD_ITEM_REQUEST -> handleAddItem -> ItemFactory.
    public NetworkMessage addItem(ItemRequestPayload item) throws Exception {
        return request(MessageType.ADD_ITEM_REQUEST, item);
    }

    // updateItem() - Ai gọi: SellerDashboardController.saveItem() khi đang chọn sản phẩm -> UPDATE_ITEM_REQUEST -> handleUpdateItem.
    public NetworkMessage updateItem(ItemRequestPayload item) throws Exception {
        return request(MessageType.UPDATE_ITEM_REQUEST, item);
    }

    // deleteItem() - Ai gọi: SellerDashboardController.deleteItem() (nút "Xóa") -> DELETE_ITEM_REQUEST -> handleDeleteItem.
    public NetworkMessage deleteItem(String itemId) throws Exception {
        return request(MessageType.DELETE_ITEM_REQUEST, itemId);
    }

    /**
     * Danh sách mọi tài khoản (Admin).
     */
    // Ai gọi: AdminController.reload() -> GET_USERS_REQUEST -> handleGetUsers (chỉ Admin).
    @SuppressWarnings("unchecked")
    public List<UserDTO> getUsers() throws Exception {
        NetworkMessage res = request(MessageType.GET_USERS_REQUEST, null);
        failIfError(res);
        return (List<UserDTO>) res.getPayload();
    }

    // banUser() - Ai gọi: AdminController.ban() (nút "Khóa") -> BAN_USER_REQUEST -> handleSetUserActive(false).
    public NetworkMessage banUser(String userId) throws Exception {
        return request(MessageType.BAN_USER_REQUEST, userId);
    }

    // unbanUser() - Ai gọi: AdminController.unban() (nút "Mở khóa") -> UNBAN_USER_REQUEST -> handleSetUserActive(true).
    public NetworkMessage unbanUser(String userId) throws Exception {
        return request(MessageType.UNBAN_USER_REQUEST, userId);
    }

    // request() - tiện ích: tạo NetworkMessage loại type kèm payload rồi sendRequest (chờ 5 giây).
    private NetworkMessage request(MessageType type, Object payload) throws Exception {
        return sendRequest(NetworkMessage.createRequest(type, payload));
    }

    // updateUserFrom() - phản hồi thành công có UserDTO thì cập nhật currentUser (số dư mới). Ai gọi: refreshProfile(), deposit().
    private NetworkMessage updateUserFrom(NetworkMessage res) {
        if (res.isSuccess() && res.getPayload() instanceof UserDTO user) {
            this.currentUser = user;
        }
        return res;
    }

    // Phản hồi lỗi thì ném ngoại lệ mang đúng câu báo lỗi của server.
    // Ai gọi: getMyItems(), getUsers() - các hàm trả về danh sách chứ không trả NetworkMessage.
    private static void failIfError(NetworkMessage res) {
        if (!res.isSuccess()) {
            throw new IllegalStateException(res.getErrorMessage());
        }
    }

    // ==========================================
    // Quản lý Listener và Đóng kết nối
    // ==========================================

    // addEventListener() - đăng ký màn hình nhận sự kiện realtime (Observer). Ai gọi: onShow() của LiveAuction/AuctionList/SellerDashboard.
    public void addEventListener(AuctionEventListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    // removeEventListener() - gỡ màn hình khỏi danh sách nghe. Ai gọi: onHide() của các màn hình đó.
    public void removeEventListener(AuctionEventListener listener) {
        listeners.remove(listener);
    }

    /*
     * disconnect() - đóng luồng vào/ra + socket, báo lỗi cho mọi yêu cầu đang chờ,
     * rồi gọi onDisconnected (LoginController.onConnectionLost: báo mất kết nối, về màn đăng nhập).
     * Ai gọi : listenForServerMessages() khi server tắt/mất mạng; ClientSession.close() khi đóng app.
     */
    public synchronized void disconnect() {
        if (!connected) {
            return;
        }
        connected = false;

        try {
            if (in != null) {
                in.close();
            }
        } catch (IOException ignored) {}

        try {
            if (out != null) {
                out.close();
            }
        } catch (IOException ignored) {}

        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignored) {}

        CompletableFuture<NetworkMessage> future;
        while ((future = pendingResponseQueue.poll()) != null) {
            future.completeExceptionally(new IOException("Kết nối đã bị đóng"));
        }

        LOGGER.info("AuctionClient đã ngắt kết nối an toàn.");

        Runnable callback = onDisconnected;
        if (callback != null) {
            callback.run();
        }
    }

    // setOnDisconnected() - đặt việc cần làm khi mất kết nối. Ai gọi: LoginController.login() (gắn onConnectionLost), ClientSession.close() (gỡ ra).
    public void setOnDisconnected(Runnable onDisconnected) {
        this.onDisconnected = onDisconnected;
    }

    // isConnected() - còn kết nối không. Ai gọi: ClientSession.connect() để biết có cần tạo kết nối mới.
    public boolean isConnected() {
        return connected && socket != null && !socket.isClosed();
    }

    // getCurrentUser() - tài khoản đang đăng nhập (null nếu chưa). Ai gọi: ClientSession.user() -> BaseController.user() ở mọi màn hình.
    public UserDTO getCurrentUser() {
        return currentUser;
    }
}
