package client.controller;

import client.network.AuctionClient;
import client.view.NavigationManager;
import common.network.NetworkMessage;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;

/**
 * Màn hình đăng nhập: kết nối server (nếu chưa), gửi số điện thoại và mật khẩu.
 * Thành công thì sang danh sách phiên; thất bại thì hiện lý do server trả về.
 */
// [TIEU CHI 10 - MVC + DAO] Controller màn hình đăng nhập (View: login.fxml).
// [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Đăng nhập.
public class LoginController extends BaseController {
    @FXML
    private TextField phoneField;
    @FXML
    private PasswordField passwordField;
    @FXML
    private Button loginButton;
    @FXML
    private Label messageLabel;
    @FXML
    private Label serverLabel;

    /*
     * onShow() - màn hình đăng nhập vừa mở.
     * Ai gọi : NavigationManager.show(LOGIN, ...), lúc mở app, khi Đăng xuất,
     *          sau khi đăng ký thành công hoặc khi mất kết nối.
     * Làm gì : hiện địa chỉ server đang dùng; nếu màn hình trước gửi kèm thông báo
     *          (String, ví dụ "Đăng ký thành công") thì hiện màu xanh.
     */
    @Override
    public void onShow(Object parameter) {
        serverLabel.setText("Server: " + session.host() + ":" + session.port());
        if (parameter instanceof String notice) {
            showSuccess(messageLabel, notice);
        }
    }

    /*
     * login() - nút "Đăng nhập" (login.fxml: onAction="#login"; Enter ở 2 ô nhập cũng gọi).
     * Luồng  : kiểm tra không để trống -> khóa nút -> luồng nền: session.connect()
     *          (mở socket nếu chưa có) -> gắn onConnectionLost -> AuctionClient.loginRequest
     *          (LOGIN_REQUEST) -> server ClientHandler.handleLogin -> AuctionManager.login
     *          kiểm tra số điện thoại, mật khẩu, tài khoản không bị khóa
     *          -> phản hồi LOGIN_RESPONSE -> onLoginResult() trên luồng giao diện.
     * Lỗi    : không kết nối được thì mở lại nút và hiện "Không kết nối được tới server".
     */
    @FXML
    private void login() {
        String phone = phoneField.getText() == null ? "" : phoneField.getText().trim();
        String password = passwordField.getText() == null ? "" : passwordField.getText();

        if (phone.isEmpty() || password.isEmpty()) {
            showError(messageLabel, "Vui lòng nhập số điện thoại và mật khẩu");
            return;
        }

        loginButton.setDisable(true);
        messageLabel.setText("Đang đăng nhập...");

        session.run(() -> {
            AuctionClient client = session.connect();
            client.setOnDisconnected(this::onConnectionLost);
            return client.loginRequest(phone, password);
        }, this::onLoginResult, error -> {
            loginButton.setDisable(false);
            showError(messageLabel, describe(error));
        });
    }

    /*
     * onLoginResult() - xử lý phản hồi đăng nhập (chạy trên luồng giao diện).
     * Ai gọi : login(), qua session.run.
     * Làm gì : thành công -> sang màn hình danh sách phiên (AUCTION_LIST);
     *          thất bại -> hiện lý do server trả (sai mật khẩu, tài khoản bị khóa...).
     */
    private void onLoginResult(NetworkMessage response) {
        loginButton.setDisable(false);
        if (response.isSuccess()) {
            navigation.show(NavigationManager.AUCTION_LIST);
        } else {
            showError(messageLabel, response.getErrorMessage());
        }
    }

    /*
     * Gọi từ luồng mạng khi mất kết nối. Chuyển về luồng giao diện, quay lại màn hình
     * đăng nhập (trừ khi đang ở đó) và báo cho người dùng.
     */
    private void onConnectionLost() {
        Platform.runLater(() -> {
            if (navigation.currentController() instanceof LoginController) {
                return;
            }
            navigation.show(NavigationManager.LOGIN, null);
            if (navigation.currentController() instanceof LoginController login) {
                showError(login.messageLabel, "Mất kết nối tới server. Vui lòng đăng nhập lại.");
            }
        });
    }

    /*
     * openRegister() - link "Chưa có tài khoản? Đăng ký" (login.fxml: #openRegister).
     * Luồng  : NavigationManager.show(REGISTER) -> RegisterController. Không gửi gì lên server.
     */
    @FXML
    private void openRegister() {
        navigation.show(NavigationManager.REGISTER);
    }
}
