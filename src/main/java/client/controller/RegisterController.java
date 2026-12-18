package client.controller;

import client.view.NavigationManager;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;

/**
 * Màn hình đăng ký. Kiểm tra nhanh ở client (thiếu dữ liệu, mật khẩu nhập lại sai);
 * luật đầy đủ (10 số, 8–15 ký tự, trùng số điện thoại) do server kiểm tra.
 */
// [TIEU CHI 10 - MVC + DAO] Controller màn hình đăng ký (View: register.fxml).
// [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Đăng ký tài khoản.
public class RegisterController extends BaseController {
    private static final String BIDDER = "Người mua (BIDDER)";
    private static final String SELLER = "Người bán (SELLER)";

    @FXML
    private TextField nameField;
    @FXML
    private TextField phoneField;
    @FXML
    private PasswordField passwordField;
    @FXML
    private PasswordField confirmField;
    @FXML
    private TextField addressField;
    @FXML
    private ComboBox<String> roleBox;
    @FXML
    private Button registerButton;
    @FXML
    private Label messageLabel;

    /*
     * initialize() - FXMLLoader tự gọi sau khi gắn xong các @FXML.
     * Làm gì : đổ 2 lựa chọn vai trò (Người mua / Người bán) vào ô chọn, chọn sẵn Người mua.
     *          Không có ADMIN: admin không đăng ký qua giao diện.
     */
    @FXML
    private void initialize() {
        roleBox.setItems(FXCollections.observableArrayList(BIDDER, SELLER));
        roleBox.getSelectionModel().selectFirst();
    }

    /*
     * register() - nút "Đăng ký" (register.fxml: onAction="#register").
     * Luồng  : kiểm tra nhanh ở client (không trống, mật khẩu nhập lại khớp) ->
     *          luồng nền: session.connect() -> AuctionClient.register (REGISTER_REQUEST)
     *          -> server ClientHandler.handleRegister -> AuctionManager.register
     *          (kiểm tra 10 số, 8-15 ký tự, trùng SĐT; tạo new Bidder/new Seller)
     *          -> thành công: quay về đăng nhập kèm "Đăng ký thành công. Hãy đăng nhập.";
     *             thất bại: hiện lý do server trả.
     */
    @FXML
    private void register() {
        String name = text(nameField);
        String phone = text(phoneField);
        String password = passwordField.getText();
        String address = text(addressField);

        if (name.isEmpty() || phone.isEmpty() || password.isEmpty()) {
            showError(messageLabel, "Vui lòng nhập họ tên, số điện thoại và mật khẩu");
            return;
        }
        if (!password.equals(confirmField.getText())) {
            showError(messageLabel, "Mật khẩu nhập lại không khớp");
            return;
        }

        String role = SELLER.equals(roleBox.getValue()) ? "SELLER" : "BIDDER";
        registerButton.setDisable(true);

        session.run(() -> session.connect().register(name, phone, password, address, role), response -> {
            registerButton.setDisable(false);
            if (response.isSuccess()) {
                navigation.show(NavigationManager.LOGIN, "Đăng ký thành công. Hãy đăng nhập.");
            } else {
                showError(messageLabel, response.getErrorMessage());
            }
        }, error -> {
            registerButton.setDisable(false);
            showError(messageLabel, describe(error));
        });
    }

    // text() - đọc ô nhập, cắt khoảng trắng hai đầu; ô null thì trả "". Chỉ register() dùng.
    private static String text(TextField field) {
        return field.getText() == null ? "" : field.getText().trim();
    }

    // backToLogin() - link "Đã có tài khoản? Đăng nhập" (#backToLogin): quay về màn hình đăng nhập.
    @FXML
    private void backToLogin() {
        navigation.show(NavigationManager.LOGIN);
    }
}
