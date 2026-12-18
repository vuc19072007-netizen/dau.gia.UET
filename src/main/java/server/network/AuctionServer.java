package server.network;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import common.network.NetworkMessage;
import model.auction.Auction;
import service.AuctionManager;

/**
 * Lớp điều phối mạng Socket Server chính trong hệ thống Đấu giá Trực tuyến.
 * Quản lý ServerSocket, Thread Pool kết nối các Client, lưu danh sách ClientHandler hoạt động
 * và phân phối thông điệp phát sóng (Broadcast) theo thời gian thực (Realtime).
 */
// [TIEU CHI 9 - Client-Server] Server TCP: nhận kết nối của các client.
// [TIEU CHI 8 - Realtime] broadcast() gửi sự kiện tới mọi client đang kết nối.
public class AuctionServer {
    private static final Logger LOGGER = Logger.getLogger(AuctionServer.class.getName());

    public static final int DEFAULT_PORT = 8888;

    private final int port;
    private ServerSocket serverSocket;
    private final ExecutorService clientThreadPool;
    // [TIEU CHI 7 - Đồng thời] CopyOnWriteArrayList: duyệt để broadcast an toàn trong lúc client khác vào/ra.
    private final List<ClientHandler> connectedClients = new CopyOnWriteArrayList<>();
    private final AuctionNetworkBroadcaster broadcaster;

    private volatile boolean running = false;
    private Thread acceptorThread;

    // Constructor dùng cổng mặc định 8888.
    public AuctionServer() {
        this(DEFAULT_PORT);
    }

    // Constructor. Ai gọi: ServerLauncher.main(), các test. Tạo thread pool cho client và AuctionNetworkBroadcaster (observer mạng); CHƯA mở cổng (start() mới mở).
    public AuctionServer(int port) {
        this.port = port;
        // Dùng CachedThreadPool để tự động mở rộng theo số lượng Client kết nối
        // và tái sử dụng các Thread đã giải phóng.
        // [TIEU CHI 7 - Đồng thời] Thread pool: mỗi client được phục vụ trên một luồng riêng.
        this.clientThreadPool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r);
            t.setName("client-handler-" + t.threadId());
            t.setDaemon(true);
            return t;
        });
        this.broadcaster = new AuctionNetworkBroadcaster(this);
    }

    /**
     * Khởi động Socket Server, mở ServerSocket và bắt đầu chấp nhận kết nối.
     */
    public synchronized void start() throws IOException {
        if (running) {
            LOGGER.warning("AuctionServer đã đang chạy!");
            return;
        }

        // Đảm bảo đồng hồ cập nhật phiên của AuctionManager đã được bật
        AuctionManager.getInstance().startClock();

        // Gắn Broadcaster vào tất cả các phiên hiện có để lắng nghe sự kiện
        for (Auction auction : AuctionManager.getInstance().getAllAuction()) {
            attachAuction(auction);
        }

        // [TIEU CHI 9 - Client-Server] Mở cổng lắng nghe trên mọi địa chỉ mạng của máy (máy khác vào bằng IP LAN).
        serverSocket = new ServerSocket(port);
        running = true;

        LOGGER.info(() -> "AuctionServer đã khởi động thành công trên cổng: " + port);

        // Luồng chấp nhận kết nối từ Client (Acceptor Loop)
        // [TIEU CHI 7 - Đồng thời] Luồng riêng 'server-acceptor' chờ client mới.
        acceptorThread = new Thread(this::listenForClients, "server-acceptor");
        acceptorThread.setDaemon(true);
        acceptorThread.start();
    }

    /*
     * listenForClients() - vòng lặp chạy trên luồng "server-acceptor" (tạo trong start()).
     * Mỗi lần accept() có client mới: tạo ClientHandler -> registerClient (để broadcast tới)
     * -> submit vào thread pool để run() phục vụ client đó. Dừng khi stop() đóng ServerSocket.
     */
    private void listenForClients() {
        while (running && !serverSocket.isClosed()) {
            try {
                // [TIEU CHI 9 - Client-Server] Chờ và nhận một client kết nối.
                Socket clientSocket = serverSocket.accept();
                LOGGER.info(() -> "Client mới kết nối từ: " + clientSocket.getRemoteSocketAddress());

                ClientHandler handler = new ClientHandler(this, clientSocket);
                registerClient(handler);
                clientThreadPool.submit(handler);

            } catch (SocketException e) {
                if (!running) {
                    LOGGER.info("ServerSocket đã đóng khi dừng server.");
                    break;
                }
                LOGGER.log(Level.WARNING, "Lỗi Socket khi chấp nhận Client: " + e.getMessage(), e);
            } catch (IOException e) {
                if (running) {
                    LOGGER.log(Level.SEVERE, "Lỗi I/O khi chấp nhận kết nối Client", e);
                }
            }
        }
    }

    /**
     * Dừng Socket Server, đóng tất cả các kết nối Client và giải phóng Thread Pool.
     */
    public synchronized void stop() {
        if (!running) {
            return;
        }

        LOGGER.info("Đang dừng AuctionServer...");
        running = false;

        // Đóng ServerSocket
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "Lỗi khi đóng ServerSocket", e);
            }
        }

        // Đóng toàn bộ các ClientHandler đang hoạt động
        for (ClientHandler client : connectedClients) {
            client.close();
        }
        connectedClients.clear();

        // Tắt Thread Pool
        clientThreadPool.shutdown();
        try {
            if (!clientThreadPool.awaitTermination(2, TimeUnit.SECONDS)) {
                clientThreadPool.shutdownNow();
            }
        } catch (InterruptedException e) {
            clientThreadPool.shutdownNow();
            Thread.currentThread().interrupt();
        }

        LOGGER.info("AuctionServer đã dừng hoàn toàn.");
    }

    /**
     * Phát sóng thông điệp (Broadcast) tới toàn bộ Client đang kết nối.
     *
     * @param message Gói tin NetworkMessage cần gửi
     */
    // [TIEU CHI 8 - Realtime] Gửi một thông báo tới TẤT CẢ client.
    public void broadcast(NetworkMessage message) {
        broadcast(message, null);
    }

    /**
     * Phát sóng thông điệp tới toàn bộ Client ngoại trừ một Client cụ thể (ví dụ Client vừa gửi bid).
     *
     * @param message Gói tin NetworkMessage cần gửi
     * @param excludeClient ClientHandler cần loại trừ (hoặc null nếu gửi cho tất cả)
     */
    public void broadcast(NetworkMessage message, ClientHandler excludeClient) {
        if (message == null) {
            return;
        }

        for (ClientHandler client : connectedClients) {
            if (excludeClient != null && client.equals(excludeClient)) {
                continue;
            }
            try {
                client.sendMessage(message);
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, "Không thể gửi broadcast tới client: " + client, e);
            }
        }
    }

    /**
     * Đăng ký một ClientHandler vào danh sách kết nối.
     */
    public void registerClient(ClientHandler client) {
        if (client != null && !connectedClients.contains(client)) {
            connectedClients.add(client);
            LOGGER.info(() -> "Đã đăng ký Client. Tổng số Client đang kết nối: " + connectedClients.size());
        }
    }

    /**
     * Hủy đăng ký ClientHandler khi ngắt kết nối.
     */
    public void unregisterClient(ClientHandler client) {
        if (client != null) {
            connectedClients.remove(client);
            LOGGER.info(() -> "Đã hủy đăng ký Client. Tổng số Client còn lại: " + connectedClients.size());
        }
    }

    /**
     * Gắn bộ quan sát Realtime Broadcaster vào một phiên đấu giá.
     */
    public void attachAuction(Auction auction) {
        if (auction != null && broadcaster != null) {
            // [TIEU CHI 3 - Design Pattern] OBSERVER: gắn observer mạng vào phiên.
            // [TIEU CHI 8 - Realtime] Từ đây mọi lượt đặt giá của phiên được phát tới client.
            auction.addObserver(broadcaster);
        }
    }

    // getPort() - trả về cổng server đang lắng nghe.
    public int getPort() {
        if (serverSocket != null && !serverSocket.isClosed()) {
            return serverSocket.getLocalPort();
        }
        return port;
    }

    // isRunning() - hỏi: server đang chạy không.
    public boolean isRunning() {
        return running;
    }

    // getConnectedClientCount() - trả về số client đang kết nối.
    public int getConnectedClientCount() {
        return connectedClients.size();
    }

    // getConnectedClients() - trả về bản sao danh sách ClientHandler đang kết nối.
    public List<ClientHandler> getConnectedClients() {
        return List.copyOf(connectedClients);
    }

    // getBroadcaster() - trả về AuctionNetworkBroadcaster (observer mạng) của server.
    public AuctionNetworkBroadcaster getBroadcaster() {
        return broadcaster;
    }
}
