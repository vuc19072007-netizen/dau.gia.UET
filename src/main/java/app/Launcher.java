package app;

/**
 * Lớp main phụ để chạy client trực tiếp trong IDE.
 * <p>
 * Khi chạy thẳng một lớp kế thừa javafx.application.Application mà JavaFX không
 * nằm trên module path, Java báo "JavaFX runtime components are missing".
 * Gọi qua một lớp main bình thường như lớp này thì không gặp lỗi đó.
 */
public final class Launcher {
    // Constructor private: lớp chỉ có main, không cần tạo đối tượng.
    private Launcher() {
    }

    /*
     * main() - nút ▶ chạy CLIENT trong IntelliJ.
     * Làm gì : gọi AuctionApp.main(args). Tham số như --host=IP được chuyển tiếp nguyên vẹn.
     * Luồng  : Launcher.main -> AuctionApp.main -> launch -> AuctionApp.start -> màn hình đăng nhập.
     */
    public static void main(String[] args) {
        AuctionApp.main(args);
    }
}
