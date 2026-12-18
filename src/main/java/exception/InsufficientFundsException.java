package exception;

/**
 * Ngoại lệ dùng chung khi số dư không đủ để thực hiện giao dịch
 * (đặt cọc, thanh toán, rút tiền...).
 */
// [TIEU CHI 6 - Xử lý lỗi & ngoại lệ] Ngoại lệ riêng: không đủ tiền (kế thừa IllegalArgumentException).
public class InsufficientFundsException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    // Constructor. Ai ném: Bidder/Seller khi không đủ số dư khả dụng (khóa tiền, rút tiền, bật auto-bid).
    public InsufficientFundsException(String message) {
        super(message);
    }

    // Constructor kèm nguyên nhân gốc (cause).
    public InsufficientFundsException(String message, Throwable cause) {
        super(message, cause);
    }
}