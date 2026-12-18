package server.network;

import java.io.EOFException;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.math.BigDecimal;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import common.network.MessageType;
import common.network.NetworkMessage;
import common.network.payload.*;
import model.auction.Auction;
import model.item.Item;
import model.item.ItemType;
import model.user.Admin;
import model.user.Bidder;
import model.user.Seller;
import model.user.User;
import service.AuctionManager;

/**
 * Xử lý kết nối, giao tiếp hai chiều và phiên làm việc (Session) của từng Client riêng biệt.
 * Chạy trên một luồng do Thread Pool của AuctionServer phân bổ.
 *
 * Nguyên tắc kỹ thuật mạng & luồng đối tượng:
 * 1. Khởi tạo luồng: Luôn tạo ObjectOutputStream và flush() TRƯỚC khi tạo ObjectInputStream
 *    để tránh deadlock truyền nhận header của luồng đối tượng.
 * 2. Tránh object caching: Sau mỗi lần out.writeObject() và out.flush(), phải gọi out.reset()
 *    để JVM xóa bộ đệm đối tượng cũ, đảm bảo Client luôn nhận được trạng thái mới nhất.
 * 3. An toàn luồng (Thread-safety): Mọi thao tác ghi vào ObjectOutputStream được bảo vệ
 *    bằng writeLock đồng bộ (synchronized) để tránh phân mảnh gói tin khi Server broadcast
 *    cùng lúc với phản hồi kết quả của luồng này.
 */
// [TIEU CHI 9 - Client-Server] Phục vụ MỘT client: đọc yêu cầu, gọi AuctionManager/Auction, gửi phản hồi.
// [TIEU CHI 7 - Đồng thời] Runnable: chạy trên một luồng của thread pool.
public class ClientHandler implements Runnable {
    private static final Logger LOGGER = Logger.getLogger(ClientHandler.class.getName());

    private final AuctionServer server;
    private final Socket socket;

    private ObjectOutputStream out;
    private ObjectInputStream in;

    private volatile boolean connected = true;
    private final Object writeLock = new Object();

    // Tài khoản đã xác thực của Client trong phiên kết nối này
    private User authenticatedUser;

    // Constructor. Ai gọi: AuctionServer.listenForClients() mỗi khi có client mới kết nối (1 client = 1 ClientHandler).
    public ClientHandler(AuctionServer server, Socket socket) {
        if (server == null || socket == null) {
            throw new IllegalArgumentException("AuctionServer và Socket không được null");
        }
        this.server = server;
        this.socket = socket;
    }

    /*
     * run() - vòng đời của một kết nối, chạy trên 1 luồng "client-handler-N" của thread pool
     * (AuctionServer.listenForClients gọi clientThreadPool.submit(handler)).
     * Làm gì : tạo luồng ghi/đọc object -> lặp: đọc NetworkMessage -> handleMessage();
     *          client ngắt (EOF/SocketException) thì thoát vòng -> close().
     */
    @Override
    public void run() {
        try {
            // Bước 1: Khởi tạo luồng tuần tự theo chuẩn Java Object Serialization
            // [TIEU CHI 9 - Client-Server] Tạo luồng ghi trước + flush, rồi mới tạo luồng đọc (tránh hai bên chờ nhau).
            out = new ObjectOutputStream(socket.getOutputStream());
            out.flush(); // Bắt buộc flush để đẩy header sang Client trước khi Client tạo InputStream
            in = new ObjectInputStream(socket.getInputStream());

            LOGGER.info(() -> "Khởi tạo thành công luồng Object I/O cho client: " + socket.getRemoteSocketAddress());

            // Bước 2: Vòng lặp nhận và xử lý thông điệp từ Client
            while (connected && !socket.isClosed()) {
                try {
                    Object received = in.readObject();

                    if (received instanceof NetworkMessage message) {
                        LOGGER.info(() -> String.format(
                                "[RECEIVE REQUEST] From %s: %s",
                                socket.getRemoteSocketAddress(),
                                message
                        ));
                        handleMessage(message);
                    } else if (received != null) {
                        LOGGER.warning("Nhận được đối tượng không phải NetworkMessage: " + received.getClass().getName());
                        sendMessage(NetworkMessage.createErrorResponse(
                                MessageType.ACTION_FAILED,
                                "Đối tượng gửi lên không hợp lệ, yêu cầu NetworkMessage"
                        ));
                    }
                } catch (EOFException | SocketException e) {
                    LOGGER.info(() -> "Client đã ngắt kết nối: " + socket.getRemoteSocketAddress());
                    break;
                } catch (ClassNotFoundException e) {
                    LOGGER.log(Level.WARNING, "Không tìm thấy lớp đối tượng nhận từ Client", e);
                }
            }

        } catch (IOException e) {
            if (connected) {
                LOGGER.log(Level.WARNING, "Lỗi luồng I/O với client: " + socket.getRemoteSocketAddress(), e);
            }
        } finally {
            close();
        }
    }

    /**
     * Điều hướng và xử lý thông điệp (NetworkMessage) nhận từ Client.
     */
    public void handleMessage(NetworkMessage message) {
        if (message == null || message.getType() == null) {
            sendMessage(NetworkMessage.createErrorResponse(MessageType.ACTION_FAILED, "Thông điệp rỗng hoặc thiếu Type"));
            return;
        }

        MessageType type = message.getType();

        try {
            // [TIEU CHI 9 - Client-Server] Phân loại yêu cầu theo MessageType và gọi hàm xử lý tương ứng.
            switch (type) {
                case LOGIN_REQUEST -> handleLogin(message);
                case LOGOUT_REQUEST -> handleLogout();
                case REGISTER_REQUEST -> handleRegister(message);
                case GET_AUCTIONS_REQUEST -> handleGetAuctions();
                case CREATE_AUCTION_REQUEST -> handleCreateAuction(message);
                case PLACE_BID_REQUEST -> handlePlaceBid(message);
                case PAY_AUCTION_REQUEST -> handlePayAuction(message);
                case CANCEL_AUCTION_REQUEST -> handleCancelAuction(message);
                case GET_AUCTION_DETAIL_REQUEST -> handleGetAuctionDetail(message);
                case GET_PROFILE_REQUEST -> handleGetProfile();
                case DEPOSIT_REQUEST -> handleDeposit(message);
                case SET_AUTO_BID_REQUEST -> handleSetAutoBid(message);
                case CANCEL_AUTO_BID_REQUEST -> handleCancelAutoBid(message);
                case GET_MY_ITEMS_REQUEST -> handleGetMyItems();
                case ADD_ITEM_REQUEST -> handleAddItem(message);
                case UPDATE_ITEM_REQUEST -> handleUpdateItem(message);
                case DELETE_ITEM_REQUEST -> handleDeleteItem(message);
                case GET_USERS_REQUEST -> handleGetUsers();
                case BAN_USER_REQUEST -> handleSetUserActive(message, false);
                case UNBAN_USER_REQUEST -> handleSetUserActive(message, true);
                default -> {
                    LOGGER.warning("Không hỗ trợ xử lý MessageType: " + type);
                    sendMessage(NetworkMessage.createErrorResponse(
                            MessageType.ACTION_FAILED,
                            "Loại thông điệp không được hỗ trợ từ Client: " + type
                    ));
                }
            }
        // [TIEU CHI 6 - Xử lý lỗi & ngoại lệ] Bắt mọi lỗi nghiệp vụ, gửi e.getMessage() về client dạng ACTION_FAILED (server không bị sập).
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Lỗi khi xử lý thông điệp " + type + ": " + e.getMessage(), e);
            // Gửi nguyên câu báo lỗi của nghiệp vụ (ví dụ "Giá đặt tối thiểu là 120")
            // để giao diện hiển thị thẳng cho người dùng.
            String reason = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            sendMessage(NetworkMessage.createErrorResponse(MessageType.ACTION_FAILED, reason));
        }
    }

    // ==========================================
    // Các hàm xử lý nghiệp vụ theo từng MessageType
    // ==========================================

    // [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Đăng nhập qua mạng; nhớ authenticatedUser cho kết nối này.
    // handleLogin() - LOGIN_REQUEST từ LoginController (nút "Đăng nhập"): AuctionManager.login(sđt, mật khẩu) (sai / bị khóa -> lỗi) -> trả LOGIN_RESPONSE kèm UserDTO.
    private void handleLogin(NetworkMessage message) {
        String phone = null;
        String password = null;

        Object payload = message.getPayload();
        if (payload instanceof LoginRequestPayload loginPayload) {
            phone = loginPayload.getPhoneNumber();
            password = loginPayload.getPassword();
        } else if (payload instanceof String[] creds && creds.length >= 2) {
            phone = creds[0];
            password = creds[1];
        }

        if (phone == null || password == null) {
            sendMessage(NetworkMessage.createErrorResponse(
                    MessageType.LOGIN_RESPONSE,
                    "Payload đăng nhập không hợp lệ, yêu cầu LoginRequestPayload hoặc [phone, password]"
            ));
            return;
        }

        try {
            User user = AuctionManager.getInstance().login(phone, password);
            this.authenticatedUser = user;
            LOGGER.info(() -> "Đăng nhập thành công cho người dùng: " + user.getName() + " (" + user.getRole() + ")");
            // Gửi UserDTO (không có mật khẩu) thay vì nguyên đối tượng User.
            sendMessage(NetworkMessage.createSuccessResponse(MessageType.LOGIN_RESPONSE, UserDTO.fromUser(user)));
        } catch (Exception e) {
            LOGGER.warning("Đăng nhập thất bại (" + phone + "): " + e.getMessage());
            sendMessage(NetworkMessage.createErrorResponse(MessageType.LOGIN_RESPONSE, e.getMessage()));
        }
    }

    // handleLogout() - LOGOUT_REQUEST (nút "Đăng xuất"): quên tài khoản trên kết nối này, socket vẫn mở để đăng nhập lại.
    private void handleLogout() {
        if (this.authenticatedUser != null) {
            String userName = this.authenticatedUser.getName();
            this.authenticatedUser = null;
            LOGGER.info(() -> "Người dùng đã đăng xuất: " + userName);
        }
        sendMessage(NetworkMessage.createSuccessResponse(MessageType.ACTION_SUCCESS, "Đăng xuất thành công"));
    }

    // [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Đăng ký qua mạng (gọi AuctionManager.register).
    // handleRegister() - REGISTER_REQUEST từ RegisterController (nút "Đăng ký"). Vai trò chỉ nhận BIDDER/SELLER.
    private void handleRegister(NetworkMessage message) {
        Object payload = message.getPayload();
        if (!(payload instanceof RegisterRequestPayload regPayload)) {
            sendMessage(NetworkMessage.createErrorResponse(
                    MessageType.ACTION_FAILED,
                    "Payload đăng ký không hợp lệ, yêu cầu RegisterRequestPayload"
            ));
            return;
        }

        try {
            String role = regPayload.getRole() != null ? regPayload.getRole().toUpperCase() : "BIDDER";

            // Đăng ký đi qua AuctionManager.register(): hàm này chỉ nhận BIDDER hoặc
            // SELLER. Không tự tạo Admin ở đây, nếu không bất kỳ client nào cũng tự
            // cấp quyền quản trị cho mình được bằng cách gửi role = "ADMIN".
            User newUser = AuctionManager.getInstance().register(
                    role,
                    regPayload.getName(),
                    regPayload.getPhoneNumber(),
                    regPayload.getPassword(),
                    regPayload.getAddress()
            );
            LOGGER.info(() -> "Đăng ký người dùng mới thành công: " + newUser.getName() + " (" + role + ")");
            sendMessage(NetworkMessage.createSuccessResponse(
                    MessageType.ACTION_SUCCESS,
                    "Đăng ký tài khoản thành công! Bạn có thể đăng nhập ngay bây giờ."
            ));
        } catch (Exception e) {
            LOGGER.warning(() -> "Đăng ký thất bại: " + e.getMessage());
            sendMessage(NetworkMessage.createErrorResponse(MessageType.ACTION_FAILED, e.getMessage()));
        }
    }

    // handleGetAuctions() - GET_AUCTIONS_REQUEST: AuctionManager.getAllAuction() -> mỗi phiên AuctionDTO.fromAuction -> trả danh sách. Ai gửi: AuctionListController/SellerDashboard/Admin khi tải lại.
    private void handleGetAuctions() {
        try {
            List<Auction> allAuctions = AuctionManager.getInstance().getAllAuction();
            List<AuctionDTO> dtos = new ArrayList<>();

            for (Auction auction : allAuctions) {
                dtos.add(AuctionDTO.fromAuction(auction));
            }

            sendMessage(NetworkMessage.createSuccessResponse(MessageType.ACTION_SUCCESS, dtos));
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Không thể lấy danh sách phiên đấu giá", e);
            sendMessage(NetworkMessage.createErrorResponse(
                    MessageType.ACTION_FAILED,
                    "Lỗi lấy danh sách phiên: " + e.getMessage()
            ));
        }
    }

    /*
     * Tạo phiên đấu giá. Chỉ Seller được tạo (Admin không có ví để nhận tiền).
     * Hai cách:
     * - Có itemId: dùng sản phẩm đã thêm trước bằng ADD_ITEM_REQUEST; nghiệp vụ
     *   kiểm tra người tạo phải là chủ sở hữu.
     * - Không có itemId: tạo sản phẩm mới bằng AuctionManager.addItem() (gán chủ
     *   sở hữu, đưa vào kho) rồi tạo phiên. Tạo phiên lỗi thì xóa sản phẩm vừa
     *   thêm, để kho không còn sản phẩm "rác".
     * Loại sản phẩm sai thì báo lỗi, không tự đổi thành ELECTRONICS như trước.
     */
    private void handleCreateAuction(NetworkMessage message) {
        Seller seller = requireSeller();
        if (seller == null) {
            return;
        }

        if (!(message.getPayload() instanceof CreateAuctionRequestPayload createPayload)) {
            fail("Payload tạo phiên không hợp lệ, yêu cầu CreateAuctionRequestPayload");
            return;
        }

        AuctionManager manager = AuctionManager.getInstance();
        Item item;
        boolean createdHere = false;

        if (createPayload.getItemId() != null) {
            item = manager.getItem(createPayload.getItemId());
            if (item == null) {
                fail("Không tìm thấy sản phẩm có mã: " + createPayload.getItemId());
                return;
            }
        } else {
            ItemType type = parseItemType(createPayload.getItemCategory());
            if (type == null) {
                return;
            }
            item = manager.addItem(seller, type, createPayload.getItemName(), createPayload.getStartingPrice());
            item.setDescription(createPayload.getDescription());
            createdHere = true;
        }

        Auction newAuction;
        try {
            newAuction = manager.createAuction(
                    item,
                    seller,
                    createPayload.getMinimumIncrement(),
                    createPayload.getStartTime(),
                    createPayload.getEndTime());
        } catch (RuntimeException error) {
            if (createdHere) {
                manager.removeItem(seller, item.getId());
            }
            throw error;
        }

        newAuction.setAntiSnipingEnabled(createPayload.isAntiSnipingEnabled());

        // Gắn Observer phát sóng Realtime vào phiên mới tạo
        server.attachAuction(newAuction);

        AuctionDTO dto = AuctionDTO.fromAuction(newAuction);
        LOGGER.info(() -> "Tạo phiên đấu giá mới thành công: " + newAuction.getAuctionId());
        ok(dto);
        // Mọi client đang mở danh sách thấy phiên mới ngay.
        server.broadcast(NetworkMessage.createBroadcast(MessageType.AUCTION_UPDATED_NOTIFICATION, dto));
    }

    // [TIEU CHI 5 - Chức năng đấu giá] Nhận lệnh đặt giá từ client -> gọi Auction.placeBid.
    // [TIEU CHI 9 - Client-Server] Dùng tài khoản đã đăng nhập trên kết nối, không tin id do client gửi.
    /*
     * handlePlaceBid() - PLACE_BID_REQUEST từ LiveAuctionController.placeBid (nút "Đặt giá").
     * Luồng  : phải là Bidder đã đăng nhập -> AuctionManager.getAuction -> Auction.placeBid(bidder, amount)
     *          (khóa bidLock, kiểm tra, khóa tiền, chống bắn tỉa, auto-bid đáp trả, notify)
     *          -> trả ACTION_SUCCESS; Broadcaster đã tự gửi NEW_BID_NOTIFICATION cho mọi client.
     */
    private void handlePlaceBid(NetworkMessage message) {
        if (authenticatedUser == null) {
            sendMessage(NetworkMessage.createErrorResponse(
                    MessageType.ACTION_FAILED,
                    "Vui lòng đăng nhập trước khi đặt giá"
            ));
            return;
        }

        if (!(authenticatedUser instanceof Bidder bidder)) {
            sendMessage(NetworkMessage.createErrorResponse(
                    MessageType.ACTION_FAILED,
                    "Chỉ tài khoản người mua (Bidder) mới có thể đặt giá"
            ));
            return;
        }

        Object payload = message.getPayload();
        if (!(payload instanceof PlaceBidRequestPayload bidPayload)) {
            sendMessage(NetworkMessage.createErrorResponse(
                    MessageType.ACTION_FAILED,
                    "Payload đặt giá không hợp lệ, yêu cầu PlaceBidRequestPayload"
            ));
            return;
        }

        try {
            Auction auction = AuctionManager.getInstance().getAuction(bidPayload.getAuctionId());
            if (auction == null) {
                sendMessage(NetworkMessage.createErrorResponse(
                        MessageType.ACTION_FAILED,
                        "Không tìm thấy phiên đấu giá có mã: " + bidPayload.getAuctionId()
                ));
                return;
            }

            auction.placeBid(bidder, bidPayload.getAmount());

            LOGGER.info(() -> String.format(
                    "Đặt giá thành công: %s đặt %s vào phiên %s",
                    bidder.getName(),
                    bidPayload.getAmount(),
                    auction.getAuctionId()
            ));

            sendMessage(NetworkMessage.createSuccessResponse(
                    MessageType.ACTION_SUCCESS,
                    "Đặt giá thành công! Bạn đang dẫn đầu phiên đấu giá."
            ));

        } catch (Exception e) {
            LOGGER.warning(() -> "Đặt giá thất bại: " + e.getMessage());
            sendMessage(NetworkMessage.createErrorResponse(MessageType.ACTION_FAILED, e.getMessage()));
        }
    }

    /*
     * handlePayAuction() - PAY_AUCTION_REQUEST, từ nút "Thanh toán" (LiveAuctionController.pay()).
     * Luồng  : đã đăng nhập? là Bidder? -> mã phiên -> AuctionManager.getAuction
     *          -> Auction.payAuction(bidder): phiên phải FINISHED và đúng người thắng
     *          -> trừ tiền đã khóa của người thắng, cộng cho người bán, sản phẩm SOLD,
     *          phiên PAID, notifyObservers -> Broadcaster gửi AUCTION_UPDATED
     *          -> trả ACTION_SUCCESS "Thanh toán phiên đấu giá thành công!". Lỗi -> ACTION_FAILED.
     */
    private void handlePayAuction(NetworkMessage message) {
        if (authenticatedUser == null) {
            sendMessage(NetworkMessage.createErrorResponse(
                    MessageType.ACTION_FAILED,
                    "Vui lòng đăng nhập trước khi thanh toán"
            ));
            return;
        }

        if (!(authenticatedUser instanceof Bidder bidder)) {
            sendMessage(NetworkMessage.createErrorResponse(
                    MessageType.ACTION_FAILED,
                    "Chỉ tài khoản người mua (Bidder) mới có thể thanh toán phiên đấu giá"
            ));
            return;
        }

        try {
            String auctionId = message.getPayloadAs(String.class);
            if (auctionId == null || auctionId.isBlank()) {
                sendMessage(NetworkMessage.createErrorResponse(
                        MessageType.ACTION_FAILED,
                        "Mã phiên đấu giá thanh toán không được để trống"
                ));
                return;
            }

            Auction auction = AuctionManager.getInstance().getAuction(auctionId);
            if (auction == null) {
                sendMessage(NetworkMessage.createErrorResponse(
                        MessageType.ACTION_FAILED,
                        "Không tìm thấy phiên đấu giá có mã: " + auctionId
                ));
                return;
            }

            auction.payAuction(bidder);

            LOGGER.info(() -> String.format(
                    "Thanh toán thành công: %s đã thanh toán phiên %s",
                    bidder.getName(),
                    auctionId
            ));

            sendMessage(NetworkMessage.createSuccessResponse(
                    MessageType.ACTION_SUCCESS,
                    "Thanh toán phiên đấu giá thành công!"
            ));

        } catch (Exception e) {
            LOGGER.warning(() -> "Thanh toán phiên thất bại: " + e.getMessage());
            sendMessage(NetworkMessage.createErrorResponse(MessageType.ACTION_FAILED, e.getMessage()));
        }
    }

    /*
     * handleCancelAuction() - CANCEL_AUCTION_REQUEST, từ nút "Hủy phiên" (LiveAuction / SellerDashboard / Admin).
     * Luồng  : đã đăng nhập? là Seller/Admin? -> mã phiên -> AuctionManager.getAuction
     *          -> Auction.cancelAuction(user): kiểm tra chủ phiên/Admin, phiên chưa PAID/CANCELED,
     *          hoàn tiền người dẫn đầu, CANCELED, notifyObservers -> Broadcaster gửi
     *          AUCTION_UPDATED + AUCTION_CLOSED -> trả ACTION_SUCCESS. Lỗi -> ACTION_FAILED kèm lý do.
     */
    private void handleCancelAuction(NetworkMessage message) {
        if (authenticatedUser == null) {
            sendMessage(NetworkMessage.createErrorResponse(
                    MessageType.ACTION_FAILED,
                    "Vui lòng đăng nhập trước khi hủy phiên đấu giá"
            ));
            return;
        }

        if (!(authenticatedUser instanceof Seller) && !(authenticatedUser instanceof Admin)) {
            sendMessage(NetworkMessage.createErrorResponse(
                    MessageType.ACTION_FAILED,
                    "Chỉ người bán (Seller) hoặc Quản trị viên (Admin) mới có quyền hủy phiên"
            ));
            return;
        }

        try {
            String auctionId = message.getPayloadAs(String.class);
            if (auctionId == null || auctionId.isBlank()) {
                sendMessage(NetworkMessage.createErrorResponse(
                        MessageType.ACTION_FAILED,
                        "Mã phiên đấu giá cần hủy không được để trống"
                ));
                return;
            }

            Auction auction = AuctionManager.getInstance().getAuction(auctionId);
            if (auction == null) {
                sendMessage(NetworkMessage.createErrorResponse(
                        MessageType.ACTION_FAILED,
                        "Không tìm thấy phiên đấu giá có mã: " + auctionId
                ));
                return;
            }

            auction.cancelAuction(authenticatedUser);

            LOGGER.info(() -> String.format(
                    "Hủy phiên thành công: %s đã hủy phiên %s",
                    authenticatedUser.getName(),
                    auctionId
            ));

            sendMessage(NetworkMessage.createSuccessResponse(
                    MessageType.ACTION_SUCCESS,
                    "Đã hủy phiên đấu giá và hoàn tiền cho người đặt giá (nếu có)."
            ));

        } catch (Exception e) {
            LOGGER.warning(() -> "Hủy phiên thất bại: " + e.getMessage());
            sendMessage(NetworkMessage.createErrorResponse(MessageType.ACTION_FAILED, e.getMessage()));
        }
    }

    // ==========================================
    // Chi tiết phiên, ví và đấu giá tự động
    // ==========================================

    // handleGetAuctionDetail() - GET_AUCTION_DETAIL_REQUEST (LiveAuctionController.loadDetail): trả AuctionDTO.detailOf (kèm lịch sử và auto-bid của người xem).
    private void handleGetAuctionDetail(NetworkMessage message) {
        Auction auction = findAuction(message.getPayload());
        if (auction == null) {
            return;
        }

        String viewerId = authenticatedUser == null ? null : authenticatedUser.getId();
        ok(AuctionDTO.detailOf(auction, viewerId));
    }

    // handleGetProfile() - GET_PROFILE_REQUEST: trả UserDTO mới nhất (số dư, tiền đang khóa) của người đang đăng nhập.
    private void handleGetProfile() {
        User user = requireLogin();
        if (user != null) {
            ok(UserDTO.fromUser(user));
        }
    }

    // handleDeposit() - DEPOSIT_REQUEST (nút "Nạp tiền"): chỉ Bidder -> bidder.deposit(amount) -> trả UserDTO có số dư mới.
    private void handleDeposit(NetworkMessage message) {
        Bidder bidder = requireBidder();
        if (bidder == null) {
            return;
        }

        if (!(message.getPayload() instanceof BigDecimal amount)) {
            fail("Số tiền nạp không hợp lệ");
            return;
        }

        bidder.deposit(amount);
        ok(UserDTO.fromUser(bidder));
    }

    // [TIEU CHI 14 - Auto-Bidding] Nhận yêu cầu bật auto-bid -> gọi Auction.registerAutoBid.
    // handleSetAutoBid() - SET_AUTO_BID_REQUEST từ LiveAuctionController.enableAutoBid (nút "Bật tự động"). Trả false nghĩa là không đủ tiền cho lượt kế.
    private void handleSetAutoBid(NetworkMessage message) {
        Bidder bidder = requireBidder();
        if (bidder == null) {
            return;
        }

        if (!(message.getPayload() instanceof AutoBidRequestPayload autoPayload)) {
            fail("Payload đấu giá tự động không hợp lệ");
            return;
        }

        Auction auction = findAuction(autoPayload.getAuctionId());
        if (auction == null) {
            return;
        }

        boolean active = auction.registerAutoBid(bidder, autoPayload.getMaxBid(), autoPayload.getIncrement());

        if (active) {
            ok("Đã bật đấu giá tự động, giá tối đa " + autoPayload.getMaxBid());
        } else {
            fail("Không bật được đấu giá tự động: số dư khả dụng không đủ cho lượt đặt tiếp theo");
        }
    }

    // handleCancelAutoBid() - CANCEL_AUTO_BID_REQUEST (nút "Tắt"): Auction.cancelAutoBid(id) -> "Đã tắt..." hoặc báo chưa bật.
    private void handleCancelAutoBid(NetworkMessage message) {
        Bidder bidder = requireBidder();
        if (bidder == null) {
            return;
        }

        Auction auction = findAuction(message.getPayload());
        if (auction == null) {
            return;
        }

        if (auction.cancelAutoBid(bidder.getId())) {
            ok("Đã tắt đấu giá tự động");
        } else {
            fail("Bạn chưa bật đấu giá tự động cho phiên này");
        }
    }

    // ==========================================
    // Quản lý sản phẩm (Seller)
    // ==========================================

    // handleGetMyItems() - GET_MY_ITEMS_REQUEST (SellerDashboardController.reloadAll): chỉ Seller -> AuctionManager.getItemsOf -> List<ItemDTO>.
    private void handleGetMyItems() {
        Seller seller = requireSeller();
        if (seller == null) {
            return;
        }

        List<ItemDTO> items = new ArrayList<>();
        for (Item item : AuctionManager.getInstance().getItemsOf(seller.getId())) {
            items.add(ItemDTO.fromItem(item));
        }
        ok(items);
    }

    // [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Seller thêm sản phẩm qua mạng.
    // handleAddItem() - ADD_ITEM_REQUEST từ SellerDashboardController.saveItem (nút "Thêm"): đổi loại -> ItemType, AuctionManager.addItem dùng ItemFactory tạo đúng lớp con.
    private void handleAddItem(NetworkMessage message) {
        Seller seller = requireSeller();
        if (seller == null) {
            return;
        }

        if (!(message.getPayload() instanceof ItemRequestPayload itemPayload)) {
            fail("Payload sản phẩm không hợp lệ");
            return;
        }

        ItemType type = parseItemType(itemPayload.getCategory());
        if (type == null) {
            return;
        }

        Item item = AuctionManager.getInstance().addItem(
                seller, type, itemPayload.getName(), itemPayload.getStartingPrice());
        item.setDescription(itemPayload.getDescription());
        ok(ItemDTO.fromItem(item));
    }

    // handleUpdateItem() - UPDATE_ITEM_REQUEST (nút "Lưu thay đổi"): AuctionManager.updateItem kiểm tra chủ sở hữu + không đang đấu giá -> trả ItemDTO mới.
    private void handleUpdateItem(NetworkMessage message) {
        Seller seller = requireSeller();
        if (seller == null) {
            return;
        }

        if (!(message.getPayload() instanceof ItemRequestPayload itemPayload)) {
            fail("Payload sản phẩm không hợp lệ");
            return;
        }

        // Kiểm tra chủ sở hữu và sản phẩm có đang trong phiên nằm ở AuctionManager.
        AuctionManager manager = AuctionManager.getInstance();
        manager.updateItem(seller, itemPayload.getItemId(), itemPayload.getName(),
                itemPayload.getStartingPrice(), itemPayload.getDescription());
        ok(ItemDTO.fromItem(manager.getItem(itemPayload.getItemId())));
    }

    // handleDeleteItem() - DELETE_ITEM_REQUEST (nút "Xóa" sản phẩm): AuctionManager.removeItem (kiểm tra chủ sở hữu, không đang đấu giá) -> "Đã xóa sản phẩm".
    private void handleDeleteItem(NetworkMessage message) {
        Seller seller = requireSeller();
        if (seller == null) {
            return;
        }

        if (!(message.getPayload() instanceof String itemId)) {
            fail("Mã sản phẩm không hợp lệ");
            return;
        }

        AuctionManager.getInstance().removeItem(seller, itemId);
        ok("Đã xóa sản phẩm");
    }

    // ==========================================
    // Quản trị (Admin)
    // ==========================================

    // handleGetUsers() - GET_USERS_REQUEST (AdminController.reload): chỉ Admin -> AuctionManager.getAllUsers -> List<UserDTO>.
    private void handleGetUsers() {
        Admin admin = requireAdmin();
        if (admin == null) {
            return;
        }

        List<UserDTO> users = new ArrayList<>();
        for (User user : AuctionManager.getInstance().getAllUsers(admin)) {
            users.add(UserDTO.fromUser(user));
        }
        ok(users);
    }

    // Khóa (active = false) hoặc mở khóa (active = true) một tài khoản.
    // [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Admin khóa / mở khóa tài khoản qua mạng.
    // Ai gửi: AdminController.ban() (BAN_USER_REQUEST -> active=false) và unban() (UNBAN_USER_REQUEST -> active=true).
    private void handleSetUserActive(NetworkMessage message, boolean active) {
        Admin admin = requireAdmin();
        if (admin == null) {
            return;
        }

        if (!(message.getPayload() instanceof String userId)) {
            fail("Mã người dùng không hợp lệ");
            return;
        }

        User target = AuctionManager.getInstance().getUser(userId);
        if (target == null) {
            fail("Không tìm thấy người dùng");
            return;
        }

        if (active) {
            admin.unBanUser(target);
        } else {
            admin.banUser(target);
        }
        ok(UserDTO.fromUser(target));
    }

    // ==========================================
    // Hàm tiện ích: kiểm tra quyền và gửi phản hồi
    // Mỗi yêu cầu phải nhận ĐÚNG MỘT phản hồi, vì client ghép phản hồi với
    // yêu cầu theo thứ tự. Các hàm require... tự gửi lỗi rồi trả null.
    // ==========================================

    // ok() - gửi phản hồi ACTION_SUCCESS kèm payload. Mọi handler dùng để trả lời thành công.
    private void ok(Object payload) {
        sendMessage(NetworkMessage.createSuccessResponse(MessageType.ACTION_SUCCESS, payload));
    }

    // fail() - gửi phản hồi ACTION_FAILED kèm câu lỗi; client hiện câu này lên messageLabel.
    private void fail(String errorMessage) {
        sendMessage(NetworkMessage.createErrorResponse(MessageType.ACTION_FAILED, errorMessage));
    }

    // requireLogin() - trả người đang đăng nhập; chưa đăng nhập thì fail(...) và trả null (handler gọi xong thấy null thì return).
    private User requireLogin() {
        if (authenticatedUser == null) {
            fail("Vui lòng đăng nhập trước");
        }
        return authenticatedUser;
    }

    // requireBidder() - như requireLogin nhưng bắt buộc là Bidder. Ai gọi: handleDeposit, handleSetAutoBid, handleCancelAutoBid.
    private Bidder requireBidder() {
        User user = requireLogin();
        if (user == null) {
            return null;
        }
        if (user instanceof Bidder bidder) {
            return bidder;
        }
        fail("Chức năng này chỉ dành cho người mua (Bidder)");
        return null;
    }

    // requireSeller() - bắt buộc là Seller. Ai gọi: handleCreateAuction, handleGetMyItems, handleAddItem, handleUpdateItem, handleDeleteItem.
    private Seller requireSeller() {
        User user = requireLogin();
        if (user == null) {
            return null;
        }
        if (user instanceof Seller seller) {
            return seller;
        }
        fail("Chức năng này chỉ dành cho người bán (Seller)");
        return null;
    }

    // requireAdmin() - bắt buộc là Admin. Ai gọi: handleGetUsers, handleSetUserActive.
    private Admin requireAdmin() {
        User user = requireLogin();
        if (user == null) {
            return null;
        }
        if (user instanceof Admin admin) {
            return admin;
        }
        fail("Chức năng này chỉ dành cho quản trị viên (Admin)");
        return null;
    }

    // findAuction() - đọc mã phiên từ payload rồi AuctionManager.getAuction; sai/không thấy thì fail và trả null. Ai gọi: các handler auto-bid, chi tiết phiên.
    private Auction findAuction(Object auctionIdPayload) {
        if (!(auctionIdPayload instanceof String auctionId) || auctionId.isBlank()) {
            fail("Mã phiên đấu giá không được để trống");
            return null;
        }

        Auction auction = AuctionManager.getInstance().getAuction(auctionId);
        if (auction == null) {
            fail("Không tìm thấy phiên đấu giá có mã: " + auctionId);
        }
        return auction;
    }

    // Đổi chuỗi loại sản phẩm thành ItemType; sai thì báo lỗi và trả null.
    private ItemType parseItemType(String category) {
        if (category == null || category.isBlank()) {
            fail("Vui lòng chọn loại sản phẩm");
            return null;
        }
        try {
            return ItemType.valueOf(category.trim().toUpperCase());
        } catch (IllegalArgumentException error) {
            fail("Loại sản phẩm không hợp lệ: " + category + " (ART, ELECTRONICS, VEHICLE)");
            return null;
        }
    }

    // ==========================================
    // Quản lý luồng gửi gói tin & Đóng kết nối
    // ==========================================

    /**
     * Gửi an toàn một gói tin NetworkMessage tới Client này.
     * Sử dụng writeLock và reset() để đảm bảo không bị deadlock hay dùng lại cache object cũ.
     */
    public void sendMessage(NetworkMessage message) {
        if (!connected || socket.isClosed()) {
            return;
        }

        // [TIEU CHI 7 - Đồng thời] Khóa ghi: luồng client và luồng broadcast không ghi chen vào cùng một socket.
        synchronized (writeLock) {
            if (out == null) {
                return;
            }
            try {
                out.writeObject(message);
                out.flush();
                out.reset();
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "Không thể gửi tin nhắn tới client: " + socket.getRemoteSocketAddress(), e);
                close();
            }
        }
    }

    /**
     * Đóng kết nối và giải phóng tài nguyên.
     */
    public void close() {
        if (!connected) {
            return;
        }
        connected = false;

        server.unregisterClient(this);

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
            if (!socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignored) {}

        LOGGER.info(() -> "Đã đóng kết nối với Client: " + socket.getRemoteSocketAddress());
    }

    // getAuthenticatedUser() - trả về người dùng đã đăng nhập trên kết nối này (null nếu chưa).
    public User getAuthenticatedUser() {
        return authenticatedUser;
    }

    // getSocket() - trả về socket của kết nối này.
    public Socket getSocket() {
        return socket;
    }

    // isConnected() - hỏi: kết nối còn mở không.
    public boolean isConnected() {
        return connected && !socket.isClosed();
    }
}