package model.user;
import java.math.BigDecimal;
// [TIEU CHI 2 - OOP] Abstraction: interface khả năng giữ tiền khi đấu giá; Bidder cài đặt.
public interface Biddable {
    void lockFunds(BigDecimal amount);

    BigDecimal unlockFunds();

    void confirmPayment(BigDecimal amount);

    boolean canAfford();

    boolean canAfford(BigDecimal amount);
}
