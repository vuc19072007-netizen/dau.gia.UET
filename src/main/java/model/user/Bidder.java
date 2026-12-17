package model.user;

import java.math.BigDecimal;
import exception.InsufficientFundsException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Người đấu giá: User cung cấp thông tin tài khoản, Payable cung cấp thao tác ví,
 * Biddable cung cấp khả năng giữ tiền và thanh toán.
 * Phương thức synchronized khóa trên chính đối tượng bidder: tại một thời điểm,
 * một luồng được xử lý số dư của người này. Gọi lại hàm synchronized trên cùng
 * đối tượng từ luồng đang giữ khóa là hợp lệ (khóa có tính reentrant).
 * Thiếu tiền thì ném InsufficientFundsException (kế thừa IllegalArgumentException).
 * <p>
 * CÁCH HIỂU VÍ TIỀN:
 *   balance          = tổng tiền trong ví.
 *   lockedBalance    = phần đang bị GIỮ (đang dẫn đầu ở phiên nào đó, chưa được tiêu).
 *   khả dụng         = balance - lockedBalance  (số được phép đặt giá/rút tiếp).
 * Ví dụ: ví 50tr, đang dẫn đầu phiên A với 30tr -> locked 30tr, khả dụng 20tr.
 * Bị người khác vượt giá ở phiên A -> trả lại 30tr giữ -> khả dụng 50tr.
 * Thắng (hết giờ tự thanh toán) -> balance giảm 30tr, locked giảm 30tr.
 */
// [TIEU CHI 1 - Thiết kế lớp & cây kế thừa] Bidder kế thừa User.
// [TIEU CHI 2 - OOP] Inheritance (extends User) + Abstraction (cài 2 interface Payable, Biddable).
public class Bidder extends User implements Payable, Biddable {
    // [TIEU CHI 2 - OOP] Encapsulation: ví tiền private, chỉ đổi qua deposit/withdraw/reserveForAuction có kiểm tra.
    private BigDecimal balance;
    private BigDecimal lockedBalance; // số tiền cọc để đấu giá
    private BigDecimal maxBidLimit;   // mức giá tối đa tự động
    private boolean autoBidEnabled = false;
    // Chi tiết khoản giữ của từng phiên; vẫn giữ tổng lockedBalance theo sơ đồ.
    // UUID là khóa bí mật do Auction nắm giữ; giá trị là tiền đang giữ cho phiên.
    // Map khác tổng lockedBalance: biết chính xác khoản nào được hoàn/thanh toán.
    private final Map<UUID, BigDecimal> auctionFunds = new HashMap<>();

    /*
     * manualLockedBalance() - phần tiền giữ "thủ công" (không thuộc phiên nào).
     * Trả về: lockedBalance trừ đi tổng tiền đang giữ cho các phiên.
     * Tổng tiền khóa gồm: tiền thủ công + tiền của tất cả các phiên.
     * Hàm private này chỉ được gọi khi phương thức synchronized đã giữ khóa ví.
     */
    private BigDecimal manualLockedBalance() {
        BigDecimal auctionTotal = BigDecimal.ZERO;
        for (BigDecimal amount : auctionFunds.values()) {
            auctionTotal = auctionTotal.add(amount);
        }
        return lockedBalance.subtract(auctionTotal);
    }

    /*
     * reserveForAuction() - GIỮ tiền cho một phiên khi người này đặt giá.
     * Ai gọi : Auction.moveReservedFunds() (trong placeBid).
     * Nhận vào: key = fundsKey bí mật của phiên; total = TỔNG giá đặt mới.
     * Làm gì : chỉ giữ thêm phần chênh lệch so với lần giữ trước của cùng phiên.
     * Trả về : không.
     * Ném lỗi: IllegalArgumentException nếu tham số sai hoặc giảm giá giữ;
     *          InsufficientFundsException nếu phần thêm vượt số dư khả dụng
     *          (khi ném lỗi, ví KHÔNG bị thay đổi).
     * key được phiên giữ kín. total là tổng giá đặt, không phải phần tăng thêm.
     */
    // [TIEU CHI 7 - Đồng thời] synchronized trên ví: một thời điểm chỉ một luồng sửa số dư người này.
    // [TIEU CHI 6 - Xử lý lỗi & ngoại lệ] Thiếu tiền -> ném InsufficientFundsException, ví không bị đổi.
    public synchronized void reserveForAuction(UUID key, BigDecimal total) {
        if (key == null || total == null || total.signum() <= 0) {
            throw new IllegalArgumentException("Khoản giữ không hợp lệ");
        }
        // Chưa từng giữ tiền cho phiên thì old = 0.
        BigDecimal old = auctionFunds.getOrDefault(key, BigDecimal.ZERO);
        // Ví dụ đã giữ 100, đặt lên 150 thì chỉ cần thêm 50.
        // BigDecimal không sửa chính nó; add/subtract trả về một giá trị mới.
        BigDecimal extra = total.subtract(old);
        if (extra.signum() < 0) {
            throw new IllegalArgumentException("Không được giảm giá giữ");
        }
        if (extra.compareTo(getAvailableBalance()) > 0) {
            throw new InsufficientFundsException("Số dư khả dụng không đủ");
        }
        auctionFunds.put(key, total);
        lockedBalance = lockedBalance.add(extra);
        markUpdated();
    }

    /*
     * releaseAuctionFunds() - TRẢ LẠI tiền đã giữ cho một phiên.
     * Ai gọi : Auction khi người này bị vượt giá, hoặc khi phiên bị hủy.
     * Trả về : không.
     * Hoàn tiền phiên: giảm tiền khóa, không cộng balance vì lúc giữ chưa trừ balance.
     * Nếu khoản đã được xóa thì không làm gì, tránh hoàn cùng khoản hai lần.
     */
    public synchronized void releaseAuctionFunds(UUID key) {
        BigDecimal amount = auctionFunds.remove(key);
        if (amount != null) {
            lockedBalance = lockedBalance.subtract(amount);
            markUpdated();
        }
    }

    /*
     * payAuctionFunds() - TRẢ TIỀN cho phiên đã thắng.
     * Ai gọi : Auction.closeAndSettle() khi phiên hết giờ (thanh toán tự động).
     * Nhận vào: key của phiên và số tiền phải trả (phải khớp đúng khoản đang giữ).
     * Trả về : không. Không khớp thì ném IllegalStateException.
     * Thanh toán đúng khoản giữ của phiên, đồng thời trừ tổng tiền và tiền khóa.
     * Xóa khoản giữ để không thể thanh toán cùng khoản đó thêm lần nữa.
     */
    public synchronized void payAuctionFunds(UUID key, BigDecimal amount) {
        BigDecimal reserved = auctionFunds.get(key);
        if (amount == null || amount.signum() <= 0 || reserved == null || reserved.compareTo(amount) != 0) {
            throw new IllegalStateException("Tiền thanh toán không khớp khoản giữ của phiên");
        }
        balance = balance.subtract(amount);
        lockedBalance = lockedBalance.subtract(reserved);
        auctionFunds.remove(key);
        markUpdated();
    }

    // Constructor có id (tạo lại tài khoản đã có mã). Ví bắt đầu bằng 0.
    public Bidder(String id, String name, String phoneNumber, String password, String address) {
        super(id, name, phoneNumber, password, address, "BIDDER");
        this.balance = BigDecimal.ZERO;
        this.lockedBalance = BigDecimal.ZERO;
        this.maxBidLimit = BigDecimal.ZERO;
    }

    // Constructor thường (đăng ký mới): Entity tự sinh id. Ví bắt đầu bằng 0.
    public Bidder(String name, String phoneNumber, String password, String address) {
        super(name, phoneNumber, password, address, "BIDDER");
        this.balance = BigDecimal.ZERO;
        this.lockedBalance = BigDecimal.ZERO;
        this.maxBidLimit = BigDecimal.ZERO;
    }

    /*
     * deposit() - NẠP tiền vào ví (cài đặt từ interface Payable).
     * Trả về: không. Số tiền <= 0 thì ném IllegalArgumentException.
     */
    // [TIEU CHI 2 - OOP] Polymorphism (overriding): cài đặt hàm deposit của interface Payable.
    @Override
    public synchronized void deposit(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Số tiền nạp phải lớn hơn 0");
        }
        this.balance = this.balance.add(amount);
        markUpdated();
    }

    /*
     * restoreFunds() - trả lại một phần tiền giữ THỦ CÔNG (không phải tiền phiên).
     * API cũ chỉ hoàn khoản giữ thủ công.
     * Tiền phiên khi bị vượt giá được Auction hoàn bằng releaseAuctionFunds().
     * Ném lỗi: số tiền <= 0 hoặc vượt phần đang giữ thủ công.
     */
    public synchronized void restoreFunds(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Số tiền hoàn phải lớn hơn 0!");
        }

        if (amount.compareTo(manualLockedBalance()) > 0) {
            throw new IllegalArgumentException("Số tiền hoàn vượt quá số tiền đang khóa!");
        }

        this.lockedBalance = this.lockedBalance.subtract(amount);
        markUpdated();
    }

    /*
     * enableAutoBid() - ghi nhận hạn mức tự động trên ví (API cũ của sơ đồ lớp).
     * Lưu cấu hình bật/tắt và hạn mức; chưa phải thuật toán tự động đặt giá.
     * (Thuật toán auto-bid thật nằm trong Auction.registerAutoBid/resolveAutoBids.)
     * Ném lỗi: InsufficientFundsException nếu hạn mức vượt số dư khả dụng.
     */
    public synchronized void enableAutoBid(BigDecimal maxLimit) {
        if (!canAfford(maxLimit)) {
            throw new InsufficientFundsException("Số dư khả dụng không đủ");
        }
        this.maxBidLimit = maxLimit;
        this.autoBidEnabled = true;
        markUpdated();
    }

    // disableAutoBid() - tắt cờ đấu giá tự động và đưa hạn mức về 0.
    public synchronized void disableAutoBid() {
        this.autoBidEnabled = false;
        this.maxBidLimit = BigDecimal.ZERO;
        markUpdated();
    }

    // getBalance() - Trả về: TỔNG số dư (kể cả phần đang bị giữ).
    @Override
    public synchronized BigDecimal getBalance() {
        return balance;
    }

    // getAvailableBalance() - Trả về: số dư KHẢ DỤNG = tổng - đang giữ.
    @Override
    public synchronized BigDecimal getAvailableBalance() {
        return balance.subtract(lockedBalance);
    }

    /*
     * confirmPayment() - thanh toán từ phần tiền giữ THỦ CÔNG (cài đặt từ Biddable).
     * API cũ thanh toán tiền giữ thủ công; tiền thắng phiên đi qua payAuctionFunds().
     * Ném lỗi: số tiền <= 0, vượt phần giữ thủ công, hoặc vượt tổng số dư.
     */
    @Override
    public synchronized void confirmPayment(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Số tiền thanh toán phải lớn hơn 0!");
        }
        if (amount.compareTo(manualLockedBalance()) > 0) {
            throw new IllegalArgumentException("Số tiền thanh toán vượt quá số tiền đang khóa!");
        }
        if (amount.compareTo(this.balance) > 0) {
            throw new InsufficientFundsException("Số dư không đủ để thanh toán!");
        }
        //trừ số tiền khóa của phiên đấu giá thắng
        this.balance = this.balance.subtract(amount);
        this.lockedBalance = this.lockedBalance.subtract(amount);
        markUpdated();
    }

    // canAfford() - Trả về: true nếu còn tiền khả dụng (> 0).
    // Kiểm tra khả năng tài chính (còn tiền khả dụng hay không)
    @Override
    public synchronized boolean canAfford() {
        return getAvailableBalance().compareTo(BigDecimal.ZERO) > 0;
    }

    // canAfford(amount) - OVERLOAD: Trả về true nếu amount > 0 và không vượt số dư khả dụng.
    // [TIEU CHI 2 - OOP] Polymorphism (overloading): canAfford() và canAfford(amount).
    @Override
    public synchronized boolean canAfford(BigDecimal amount) {
        return amount != null
                && amount.compareTo(BigDecimal.ZERO) > 0
                && amount.compareTo(getAvailableBalance()) <= 0;
    }

    /*
     * lockFunds() - giữ thêm tiền thủ công (cài đặt từ Biddable).
     * Giữ tiền thủ công: amount là số tiền giữ thêm.
     * Auction sử dụng reserveForAuction() để không trộn tiền giữa các phiên.
     * Ném lỗi: InsufficientFundsException nếu không đủ tiền khả dụng.
     */
    @Override
    public synchronized void lockFunds(BigDecimal amount) {
        if (!canAfford(amount)) {
            throw new InsufficientFundsException("Số dư không đủ để khóa");
        }
        this.lockedBalance = this.lockedBalance.add(amount);
        markUpdated();
    }

    /*
     * unlockFunds() - mở toàn bộ tiền giữ thủ công (cài đặt từ Biddable).
     * Trả về: số tiền vừa được mở.
     * Chỉ mở tiền giữ thủ công, không được mở khoản giữ của phiên
     */
    @Override
    public synchronized BigDecimal unlockFunds() {
        BigDecimal unlocked = manualLockedBalance();
        this.lockedBalance = this.lockedBalance.subtract(unlocked);
        markUpdated();
        return unlocked;
    }

    /*
     * withdraw() - RÚT tiền (cài đặt từ Payable).
     * Chỉ rút được phần KHẢ DỤNG: tiền đang giữ cho phiên không rút được.
     * Ném lỗi: IllegalArgumentException (số <= 0), InsufficientFundsException (vượt khả dụng).
     */
    @Override
    public synchronized void withdraw(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Số tiền rút phải lớn hơn 0!");
        }

        if (amount.compareTo(getAvailableBalance()) > 0) {
            throw new InsufficientFundsException("Số dư khả dụng không đủ để rút tiền!");
        }

        this.balance = this.balance.subtract(amount);
        markUpdated();
    }

    // Trả về: tổng tiền đang bị giữ (thủ công + mọi phiên).
    public synchronized BigDecimal getLockedBalance() {
        return lockedBalance;
    }

    // Trả về: hạn mức tự động đã lưu bằng enableAutoBid().
    public synchronized BigDecimal getMaxBidLimit() {
        return maxBidLimit;
    }

    // Trả về: true nếu cờ tự động đang bật.
    public synchronized boolean isAutoBidEnabled() {
        return autoBidEnabled;
    }
}
