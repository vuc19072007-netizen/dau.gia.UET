package client.controller;

import java.util.concurrent.Callable;
import java.util.function.Consumer;

import client.ClientSession;
import client.network.AuctionClient;
import client.view.NavigationManager;
import common.network.NetworkMessage;
import common.network.payload.UserDTO;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;

/**
 * Lớp cha của mọi controller (phần "C" trong MVC).
 * Gom các việc lặp lại: giữ NavigationManager và ClientSession, chạy yêu cầu mạng
 * trên luồng nền, hiển thị thông báo.
 * <p>
 * Controller chỉ đọc dữ liệu từ View, gọi server qua AuctionClient và đổ kết quả
 * ngược lên View. Luật nghiệp vụ (giá hợp lệ, đủ tiền...) nằm ở server.
 */
// [TIEU CHI 10 - MVC + DAO] MVC: lớp cha của mọi Controller.
// [TIEU CHI 2 - OOP] Abstraction + Inheritance: 6 controller kế thừa lớp trừu tượng này.
public abstract class BaseController {
    protected NavigationManager navigation;
    protected ClientSession session;

    /** NavigationManager gọi ngay sau khi tạo controller. */
    /*
     * init() - nhận NavigationManager và ClientSession dùng chung.
     * Ai gọi : NavigationManager.createController(), ngay sau khi tạo controller
     *          (trước cả initialize() của FXML). final: lớp con không đổi được.
     */
    public final void init(NavigationManager navigation, ClientSession session) {
        this.navigation = navigation;
        this.session = session;
    }

    /** Gọi khi màn hình được hiển thị. parameter có thể null. */
    /*
     * onShow() - màn hình vừa hiện ra.
     * Ai gọi : NavigationManager.show(), sau khi nạp FXML.
     * Lớp con override để tải dữ liệu, đăng ký listener realtime, bật đồng hồ...
     * parameter: dữ liệu màn hình trước gửi sang (ví dụ mã phiên), có thể null.
     */
    public void onShow(Object parameter) {
    }

    /** Gọi trước khi rời màn hình: gỡ listener, dừng đồng hồ... */
    /*
     * onHide() - sắp rời màn hình.
     * Ai gọi : NavigationManager.show() (trước khi mở màn hình mới) và shutdown().
     * Lớp con override để gỡ listener, dừng Timeline, tránh màn hình cũ vẫn nhận sự kiện.
     */
    public void onHide() {
    }

    /*
     * client() - AuctionClient đang kết nối (lấy từ ClientSession).
     * Ai gọi : mọi controller con, dạng request(() -> client().placeBid(...), ...).
     */
    protected AuctionClient client() {
        return session.client();
    }

    /*
     * user() - người đang đăng nhập (vai trò, số dư, id).
     * Ai gọi : controller con để ẩn/hiện nút theo vai trò và hiện số dư.
     */
    protected UserDTO user() {
        return session.user();
    }

    /** Chạy yêu cầu mạng trên luồng nền; lỗi thì hiện lên label (nếu có). */
    /*
     * run() - chạy một việc mạng trên luồng nền "client-requests".
     * Ai gọi : request() bên dưới, và controller con khi việc không trả NetworkMessage
     *          (ví dụ client().getAuctions() trả thẳng danh sách).
     * Nhận vào: work - việc gọi server; onSuccess - xử lý kết quả (chạy trên luồng
     *           giao diện); errorLabel - nơi hiện lỗi (null thì hiện hộp thoại).
     * Lỗi kỹ thuật (mất kết nối, timeout) được describe() đổi thành câu dễ hiểu.
     */
    protected <T> void run(Callable<T> work, Consumer<T> onSuccess, Label errorLabel) {
        session.run(work, onSuccess, error -> showError(errorLabel, describe(error)));
    }

    /**
     * Gửi một yêu cầu trả về NetworkMessage. Server báo thành công thì gọi
     * onSuccess với payload; thất bại thì hiện câu báo lỗi của server.
     */
    /*
     * request() - gửi MỘT yêu cầu lên server và xử lý phản hồi chuẩn.
     * Ai gọi : hầu hết các nút bấm (Đặt giá, Hủy phiên, Nạp tiền, Khóa user...).
     * Làm gì : run(work) trên luồng nền -> phản hồi ACTION_SUCCESS thì gọi
     *          onSuccess(payload); ACTION_FAILED thì hiện câu lỗi server gửi
     *          (ví dụ "Giá đặt tối thiểu là ...") lên messageLabel.
     */
    protected void request(Callable<NetworkMessage> work, Consumer<Object> onSuccess, Label messageLabel) {
        run(work, response -> {
            if (response.isSuccess()) {
                onSuccess.accept(response.getPayload());
            } else {
                showError(messageLabel, response.getErrorMessage());
            }
        }, messageLabel);
    }

    // [TIEU CHI 6 - Xử lý lỗi & ngoại lệ] Client đổi lỗi kỹ thuật thành câu dễ hiểu để hiện lên màn hình.
    /*
     * describe() - đổi một lỗi Java thành câu cho người dùng đọc.
     * Ai gọi : run() khi việc mạng ném lỗi.
     * Làm gì : đi xuống nguyên nhân gốc (getCause); ConnectException -> "Không kết nối
     *          được tới server", TimeoutException -> "Server không phản hồi",
     *          còn lại dùng message của lỗi.
     */
    protected static String describe(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        if (root instanceof java.net.ConnectException) {
            return "Không kết nối được tới server. Hãy chạy server trước.";
        }
        if (root instanceof java.util.concurrent.TimeoutException) {
            return "Server không phản hồi.";
        }
        String message = root.getMessage();
        return message == null || message.isBlank() ? root.getClass().getSimpleName() : message;
    }

    /*
     * showError() - hiện lỗi màu đỏ lên label; label null thì bật hộp thoại Alert.
     * Ai gọi : run(), request() và các controller khi kiểm tra dữ liệu nhập sai.
     */
    protected static void showError(Label label, String message) {
        if (label == null) {
            Alert alert = new Alert(Alert.AlertType.ERROR, message, ButtonType.OK);
            alert.setHeaderText(null);
            alert.show();
            return;
        }
        label.getStyleClass().removeAll("message-success");
        if (!label.getStyleClass().contains("message-error")) {
            label.getStyleClass().add("message-error");
        }
        label.setText(message);
    }

    /*
     * showSuccess() - hiện thông báo thành công màu xanh lên label.
     * Ai gọi : controller con trong onSuccess của request() (đặt giá, hủy phiên...).
     */
    protected static void showSuccess(Label label, String message) {
        label.getStyleClass().removeAll("message-error");
        if (!label.getStyleClass().contains("message-success")) {
            label.getStyleClass().add("message-success");
        }
        label.setText(message);
    }

    /** Hộp thoại xác nhận. Trả về true nếu người dùng chọn OK. */
    // Ai gọi: các nút nguy hiểm (Hủy phiên, Xóa sản phẩm, Khóa user) hỏi lại trước khi gửi.
    protected static boolean confirm(String question) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, question, ButtonType.OK, ButtonType.CANCEL);
        alert.setHeaderText(null);
        return alert.showAndWait().filter(ButtonType.OK::equals).isPresent();
    }
}
