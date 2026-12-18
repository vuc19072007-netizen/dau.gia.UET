package model.user;
import java.math.BigDecimal;
// [TIEU CHI 2 - OOP] Abstraction: interface khả năng giữ tiền khi đấu giá; Bidder cài đặt.
public interface Biddable {
    // lockFunds() - giữ thêm amount tiền (thủ công). Bidder cài đặt.
    void lockFunds(BigDecimal amount);

    // unlockFunds() - mở toàn bộ tiền giữ thủ công, trả về số vừa mở.
    BigDecimal unlockFunds();

    // confirmPayment() - trả tiền từ phần đã giữ thủ công.
    void confirmPayment(BigDecimal amount);

    // canAfford() - còn tiền khả dụng không.
    boolean canAfford();

    // canAfford(amount) - đủ tiền khả dụng cho amount không (overload).
    boolean canAfford(BigDecimal amount);
}
