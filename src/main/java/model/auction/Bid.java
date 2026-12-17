package model.auction;

import java.math.BigDecimal;
import model.Entity;
import model.user.Bidder;

/*
 * Bid - MỘT lượt đặt giá: ai đặt (bidder) và đặt bao nhiêu (amount).
 * Kế thừa Entity nên tự có id riêng và thời điểm tạo (getCreatedAt = lúc đặt giá).
 * Bất biến (immutable): hai trường đều final, không có setter -> tạo xong không đổi,
 * nên nhiều luồng đọc cùng lúc an toàn mà không cần khóa.
 * Auction tạo Bid trong placeBid()/recordBid(), lưu vào bidHistory và highestBid.
 */
// [TIEU CHI 1 - Thiết kế lớp & cây kế thừa] Bid kế thừa Entity; bất biến (final, không setter).
public class Bid extends Entity {
    // Người đặt giá.
    private final Bidder bidder;
    // Số tiền đặt (BigDecimal để tính tiền chính xác, không sai số như double).
    private final BigDecimal amount;

    /*
     * Constructor - tạo lượt đặt giá.
     * Làm gì : super() để Entity sinh id + thời gian; kiểm tra người đặt khác null
     *          và số tiền > 0; rồi gán.
     * Ném lỗi: IllegalArgumentException nếu dữ liệu sai.
     */
    public Bid(Bidder bidder, BigDecimal amount) {
        super();

        if (bidder == null) {
            throw new IllegalArgumentException(
                    "Người đặt giá không được null");
        }

        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException(
                    "Giá đặt phải lớn hơn 0");
        }

        this.bidder = bidder;
        this.amount = amount;
    }

    // Trả về: người đã đặt lượt này.
    public Bidder getBidder() {
        return bidder;
    }

    // Trả về: số tiền của lượt này.
    public BigDecimal getAmount() {
        return amount;
    }
}
