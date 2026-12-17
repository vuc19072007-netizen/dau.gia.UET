package model.user;

import java.math.BigDecimal;
import exception.InsufficientFundsException;

/*
 * Seller - người bán. Kế thừa User (thông tin tài khoản) và cài Payable (ví tiền).
 * Ví người bán đơn giản hơn Bidder: không có tiền giữ, chỉ có balance.
 * Tiền bán được cộng vào đây khi phiên hết giờ và tự thanh toán (Auction.closeAndSettle -> deposit).
 * Mọi hàm ví đều synchronized: Auction khóa ví người bán khi chuyển tiền.
 */
// [TIEU CHI 1 - Thiết kế lớp & cây kế thừa] Seller kế thừa User.
// [TIEU CHI 2 - OOP] Inheritance + Abstraction (cài interface Payable theo cách riêng của người bán).
public class Seller extends User implements Payable {
    private BigDecimal balance;

    // Constructor thường (đăng ký mới): Entity tự sinh id. Ví bắt đầu bằng 0.
    public Seller(String name, String phoneNumber, String password, String address) {
        super(name, phoneNumber, password, address, "SELLER");
        this.balance = BigDecimal.ZERO;
    }

    // Constructor có id (tạo lại tài khoản đã có mã).
    public Seller(String id, String name, String phoneNumber, String password, String address) {
        super(id, name, phoneNumber, password, address, "SELLER");
        this.balance = BigDecimal.ZERO; // Bổ sung khởi tạo để tránh lỗi NullPointerException
    }

    /*
     * deposit() - cộng tiền vào ví (tiền bán hàng hoặc nạp).
     * Trả về: không. Số tiền <= 0 thì ném IllegalArgumentException.
     */
    @Override
    public synchronized void deposit(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Số tiền giao dịch phải lớn hơn 0");
        }
        this.balance = this.balance.add(amount);
        markUpdated();
    }

    /*
     * withdraw() - rút tiền khỏi ví.
     * Ném lỗi: IllegalArgumentException (số <= 0), InsufficientFundsException (vượt số dư).
     */
    @Override
    public synchronized void withdraw(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Số tiền rút phải lớn hơn 0!");
        }
        if (amount.compareTo(this.balance) > 0) {
            throw new InsufficientFundsException(
                    "Số tiền rút (" + amount + ") vượt quá số dư hiện có (" + this.balance + ")!");
        }
        this.balance = this.balance.subtract(amount);
        markUpdated();
    }

    // Trả về: số dư hiện tại.
    @Override
    public synchronized BigDecimal getBalance() {
        return balance;
    }

    // Trả về: số dư khả dụng = số dư (người bán không có tiền bị giữ).
    @Override
    public synchronized BigDecimal getAvailableBalance() {
        return balance;
    }
}
