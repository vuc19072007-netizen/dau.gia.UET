package common.network.payload;

import java.io.Serializable;

/**
 * Payload cho REGISTER_REQUEST (Client gửi lên Server để đăng ký tài khoản).
 */
public class RegisterRequestPayload implements Serializable {
    private static final long serialVersionUID = 1L;

    private String name;
    private String phoneNumber;
    private String password;
    private String address;
    private String role; // "BIDDER", "SELLER", "ADMIN"

    // Constructor rỗng (cần cho serialization/test).
    public RegisterRequestPayload() {
    }

    // Constructor. Ai gọi: AuctionClient.register() (nút "Đăng ký"); server đọc ở ClientHandler.handleRegister.
    public RegisterRequestPayload(String name, String phoneNumber, String password, String address, String role) {
        this.name = name;
        this.phoneNumber = phoneNumber;
        this.password = password;
        this.address = address;
        this.role = role;
    }

    // getName() - trả về tên.
    public String getName() {
        return name;
    }

    // setName() - gán tên.
    public void setName(String name) {
        this.name = name;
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

    // getAddress() - trả về địa chỉ.
    public String getAddress() {
        return address;
    }

    // setAddress() - gán địa chỉ.
    public void setAddress(String address) {
        this.address = address;
    }

    // getRole() - trả về vai trò (BIDDER/SELLER/ADMIN).
    public String getRole() {
        return role;
    }

    // setRole() - gán vai trò (BIDDER/SELLER/ADMIN).
    public void setRole(String role) {
        this.role = role;
    }

    // toString() - in log, KHÔNG in mật khẩu.
    @Override
    public String toString() {
        return "RegisterRequestPayload{" +
                "name='" + name + '\'' +
                ", phoneNumber='" + phoneNumber + '\'' +
                ", address='" + address + '\'' +
                ", role='" + role + '\'' +
                '}';
    }
}

