package model.user;
import java.math.BigDecimal;
// [TIEU CHI 2 - OOP] Abstraction: interface chỉ nói 'nạp/rút được tiền', không nói cách làm. Bidder và Seller tự cài.
public interface Payable {
    // deposit() - nạp tiền vào ví. Bidder cài (nút "Nạp tiền"); Seller cài (nhận tiền khi người thắng thanh toán: Auction.payAuction).
    void deposit(BigDecimal amount);
    // withdraw() - rút tiền khỏi ví (không được vượt số dư khả dụng).
    void withdraw(BigDecimal amount);
    // getBalance() - trả về tổng số dư (gồm cả tiền đang khóa).
    BigDecimal getBalance();
    // getAvailableBalance() - trả về số dư khả dụng = tổng số dư - tiền đang bị khóa.
    BigDecimal getAvailableBalance();
}
