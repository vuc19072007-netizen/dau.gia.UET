package common.network.payload;

import java.io.Serializable;
import java.math.BigDecimal;

import model.user.Bidder;
import model.user.Payable;
import model.user.User;

/**
 * Thông tin tài khoản gửi qua mạng. KHÔNG có mật khẩu: trước đây server gửi
 * nguyên đối tượng User (kèm password) cho client sau khi đăng nhập.
 */
public class UserDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String id;
    private String name;
    private String phoneNumber;
    private String address;
    private String role;
    private boolean active;
    // Ví: Bidder và Seller có; Admin để null.
    private BigDecimal balance;
    private BigDecimal availableBalance;
    private BigDecimal lockedBalance;

    /*
     * fromUser() - chép tài khoản sang DTO, BỎ mật khẩu. Ví (balance...) chỉ có với Bidder/Seller.
     * Ai gọi : ClientHandler (handleLogin, handleGetProfile, handleDeposit, handleGetUsers, handleSetUserActive).
     */
    public static UserDTO fromUser(User user) {
        if (user == null) {
            return null;
        }

        UserDTO dto = new UserDTO();
        dto.id = user.getId();
        dto.name = user.getName();
        dto.phoneNumber = user.getPhoneNumber();
        dto.address = user.getAddress();
        dto.role = user.getRole();
        dto.active = user.isActive();

        // Payable là interface ví chung của Bidder và Seller (đa hình).
        if (user instanceof Payable wallet) {
            dto.balance = wallet.getBalance();
            dto.availableBalance = wallet.getAvailableBalance();
        }

        if (user instanceof Bidder bidder) {
            dto.lockedBalance = bidder.getLockedBalance();
        }

        return dto;
    }

    // getId() - trả về mã (id).
    public String getId() {
        return id;
    }

    // getName() - trả về tên.
    public String getName() {
        return name;
    }

    // getPhoneNumber() - trả về số điện thoại (dùng làm tên đăng nhập).
    public String getPhoneNumber() {
        return phoneNumber;
    }

    // getAddress() - trả về địa chỉ.
    public String getAddress() {
        return address;
    }

    // getRole() - trả về vai trò (BIDDER/SELLER/ADMIN).
    public String getRole() {
        return role;
    }

    // isActive() - hỏi: tài khoản còn hoạt động (true) hay bị khóa.
    public boolean isActive() {
        return active;
    }

    // getBalance() - trả về tổng số dư (gồm cả tiền đang khóa).
    public BigDecimal getBalance() {
        return balance;
    }

    // getAvailableBalance() - trả về số dư khả dụng = tổng số dư - tiền đang bị khóa.
    public BigDecimal getAvailableBalance() {
        return availableBalance;
    }

    // getLockedBalance() - trả về số tiền đang bị khóa cho các phiên đang dẫn đầu.
    public BigDecimal getLockedBalance() {
        return lockedBalance;
    }

    // isBidder() - hỏi: là Bidder (người mua).
    public boolean isBidder() {
        return "BIDDER".equals(role);
    }

    // isSeller() - hỏi: là Seller (người bán).
    public boolean isSeller() {
        return "SELLER".equals(role);
    }

    // isAdmin() - hỏi: là Admin.
    public boolean isAdmin() {
        return "ADMIN".equals(role);
    }

    // toString() - chuỗi tóm tắt để in log.
    @Override
    public String toString() {
        return name + " (" + role + ")";
    }
}
