package app;

import client.ClientSession;
import client.view.NavigationManager;
import javafx.application.Application;
import javafx.stage.Stage;

/**
 * Ứng dụng client JavaFX của hệ thống đấu giá.
 * <p>
 * Client không giữ dữ liệu nghiệp vụ: mọi thao tác (đăng nhập, đặt giá, tạo phiên...)
 * gửi qua Socket tới server, nên nhiều client trên nhiều máy cùng thấy một trạng thái.
 * <p>
 * Địa chỉ server mặc định localhost:8888, đổi bằng tham số dòng lệnh:
 * --host=192.168.1.10 --port=9000
 * hoặc thuộc tính hệ thống -Dauction.host=... -Dauction.port=...
 */
// [TIEU CHI 10 - MVC + DAO] Điểm khởi động CLIENT JavaFX; mở màn hình đăng nhập.
// [TIEU CHI 9 - Client-Server] Đọc host/port để kết nối server.
public class AuctionApp extends Application {
    private ClientSession session;
    private NavigationManager navigation;

    /*
     * start() - hàm JavaFX tự gọi khi cửa sổ ứng dụng sẵn sàng.
     * Ai gọi : JavaFX, ngay sau launch() trong main().
     * Nhận vào: stage - cửa sổ chính do JavaFX tạo.
     * Làm gì : đọc host/port (tham số --host/--port, rồi -Dauction.host/port,
     *          mặc định localhost:8888) -> tạo ClientSession (giữ kết nối) và
     *          NavigationManager (chuyển màn hình) -> mở màn hình đăng nhập.
     * Trả về : không. Chưa kết nối server ở đây; LoginController mới kết nối.
     */
    @Override
    public void start(Stage stage) {
        String host = parameter("host", System.getProperty("auction.host", "localhost"));
        int port = Integer.parseInt(parameter("port", System.getProperty("auction.port", "8888")));

        session = new ClientSession(host, port);
        navigation = new NavigationManager(stage, session);

        stage.setTitle("Đấu giá UET");
        stage.setMinWidth(900);
        stage.setMinHeight(600);
        navigation.show(NavigationManager.LOGIN);
        stage.show();
    }

    /*
     * parameter() - đọc một tham số dòng lệnh dạng --name=value.
     * Ai gọi : start(), để lấy "host" và "port".
     * Trả về : giá trị người dùng truyền vào; không có hoặc rỗng thì trả fallback.
     */
    private String parameter(String name, String fallback) {
        if (getParameters() == null) {
            return fallback;
        }
        String value = getParameters().getNamed().get(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    /*
     * stop() - JavaFX tự gọi khi đóng cửa sổ cuối cùng.
     * Làm gì : NavigationManager.shutdown() gỡ listener của màn hình đang mở,
     *          ClientSession.close() ngắt socket và dừng luồng nền.
     */
    @Override
    public void stop() {
        if (navigation != null) {
            navigation.shutdown();
        }
        if (session != null) {
            session.close();
        }
    }

    // navigation() - trả NavigationManager; chỉ test giao diện (AuctionAppTest) dùng.
    public NavigationManager navigation() {
        return navigation;
    }

    // session() - trả ClientSession đang dùng; dành cho test.
    public ClientSession session() {
        return session;
    }

    /*
     * main() - điểm vào chuẩn của ứng dụng JavaFX.
     * Ai gọi : Launcher.main() (chạy trong IDE) hoặc javafx-maven-plugin (mvn javafx:run).
     * Làm gì : launch(args) khởi động JavaFX, JavaFX sẽ gọi start().
     */
    public static void main(String[] args) {
        launch(args);
    }
}
