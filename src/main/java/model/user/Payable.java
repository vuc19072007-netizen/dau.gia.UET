package model.user;
import java.math.BigDecimal;
// [TIEU CHI 2 - OOP] Abstraction: interface chỉ nói 'nạp/rút được tiền', không nói cách làm. Bidder và Seller tự cài.
public interface Payable {
    void deposit(BigDecimal amount);
    void withdraw(BigDecimal amount);
    BigDecimal getBalance();
    BigDecimal getAvailableBalance();
}
