package exception;

/**
 * Ngoại lệ dùng chung khi thao tác không hợp lệ với trạng thái hiện tại
 * của phiên đấu giá (ví dụ: đặt giá khi phiên chưa mở, kết thúc phiên
 * chưa tới giờ, thanh toán phiên chưa kết thúc...).
 */
// [TIEU CHI 6 - Xử lý lỗi & ngoại lệ] Ngoại lệ riêng: thao tác sai trạng thái/thời gian của phiên (kế thừa IllegalStateException).
public class AuctionStateException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    // Constructor. Ai ném: Auction khi phiên sai trạng thái (đặt giá khi chưa mở/đã đóng, hủy phiên đã kết thúc...).
    public AuctionStateException(String message) {
        super(message);
    }

    // Constructor kèm nguyên nhân gốc (cause) để giữ lỗi ban đầu khi bọc lại.
    public AuctionStateException(String message, Throwable cause) {
        super(message, cause);
    }
}
