package exception;

/**
 * Ngoại lệ dùng chung khi một lượt đặt giá không hợp lệ.
 * <p>
 * Được dùng bởi {@code Auction.placeBid} khi giá không đủ bước,
 * người đặt không hợp lệ, hoặc vi phạm quy tắc đấu giá.
 * Server/GUI bắt ngoại lệ này để hiển thị lý do cho người dùng.
 */
// [TIEU CHI 6 - Xử lý lỗi & ngoại lệ] Ngoại lệ riêng: lượt đặt giá không hợp lệ (kế thừa IllegalArgumentException).
public class InvalidBidException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    // Constructor. Ai ném: Auction.placeBid khi giá không hợp lệ (thấp hơn giá tối thiểu, người bán tự đặt...).
    public InvalidBidException(String message) {
        super(message);
    }

    // Constructor kèm nguyên nhân gốc (cause).
    public InvalidBidException(String message, Throwable cause) {
        super(message, cause);
    }
}