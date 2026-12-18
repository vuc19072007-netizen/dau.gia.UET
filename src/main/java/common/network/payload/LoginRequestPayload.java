package common.network.payload;

import java.io.Serializable;

/**
 * Payload cho LOGIN_REQUEST (Client gửi lên Server để đăng nhập).
 */
public class LoginRequestPayload implements Serializable {
    private static final long serialVersionUID = 1L;

    private String phoneNumber;
    private String password;

    // Constructor rỗng (cần cho serialization/test).
    public LoginRequestPayload() {
    }

    // Constructor. Ai gọi: AuctionClient.loginRequest() (nút "Đăng nhập"); server đọc ở ClientHandler.handleLogin.
    public LoginRequestPayload(String phoneNumber, String password) {
        this.phoneNumber = phoneNumber;
        this.password = password;
    }

    // getPhoneNumber() - trả về số điện thoại (dùng làm tên đăng nhập).
    public String getPhoneNumber() {
        return phoneNumber;
    }

    // setPhoneNumber() - gán số điện thoại (dùng làm tên đăng nhập).
    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    // getPassword() - trả về mật khẩu.
    public String getPassword() {
        return password;
    }

    // setPassword() - gán mật khẩu.
    public void setPassword(String password) {
        this.password = password;
    }

    // toString() - in log, KHÔNG in mật khẩu.
    @Override
    public String toString() {
        return "LoginRequestPayload{" +
                "phoneNumber='" + phoneNumber + '\'' +
                ", password='***'" +
                '}';
    }
}

