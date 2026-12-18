package model.auction;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import exception.AuctionStateException;
import exception.InsufficientFundsException;
import exception.InvalidBidException;
import model.item.Item;
import model.item.ItemStatus;
import model.user.Bidder;
import model.user.Seller;
import model.user.User;
import model.user.Admin;

/**
 * Một phiên đấu giá: quản lý giá, lịch sử, trạng thái và danh sách Observer.
 * bidLock bảo vệ chuỗi đọc -> kiểm tra -> cập nhật, tránh hai luồng cùng dùng giá cũ.
 * notifyObservers gọi sau khi bỏ bidLock để giao diện/observer chậm không chặn đặt giá.
 * <p>
 * Lỗi nghiệp vụ dùng ngoại lệ chung của nhóm (gói exception):
 * - InvalidBidException: lượt đặt giá không hợp lệ (người đặt, số tiền, bước giá).
 * - AuctionStateException: thao tác sai trạng thái hoặc sai thời gian của phiên.
 * - InsufficientFundsException: thiếu tiền, do ví Bidder ném ra.
 * Ba lớp này kế thừa IllegalArgumentException/IllegalStateException nên code cũ
 * đang bắt hai loại đó vẫn chạy đúng.
 * <p>
 * Serializable để DataStore lưu/tải phiên ra file.
 * <p>
 * VÒNG ĐỜI CỦA MỘT PHIÊN (AuctionStatus):
 *   OPEN ----(tới startTime)----> RUNNING ----(tới endTime)----> FINISHED ----(người thắng trả tiền)----> PAID
 *     |                              |                              |
 *     +--------------------------> CANCELED <-----------------------+  (người bán/admin hủy)
 * <p>
 * MẪU CHUNG CỦA MỌI HÀM ĐỔI DỮ LIỆU TRONG LỚP NÀY:
 *   1. bidLock.lock()
 *   2. kiểm tra điều kiện, sai thì ném ngoại lệ (finally vẫn mở khóa)
 *   3. sửa dữ liệu, chụp bản sao danh sách observer
 *   4. finally { bidLock.unlock() }
 *   5. báo cho observer (ngoài khóa)
 */
// [TIEU CHI 5 - Chức năng đấu giá] Lớp trung tâm của chức năng đấu giá.
// [TIEU CHI 3 - Design Pattern] OBSERVER: Auction là subject (giữ danh sách observer, báo khi có sự kiện).
public class Auction implements Serializable {
    // Số phiên bản của lớp khi ghi ra file. Đổi cấu trúc lớp mà không đổi số này
    // thì file cũ vẫn đọc được nếu các trường còn tương thích.
    private static final long serialVersionUID = 1L;

    // Ghi log (thông báo gia hạn, observer lỗi). static: cả lớp dùng chung một logger.
    private static final Logger LOGGER =
            Logger.getLogger(Auction.class.getName());

    // Mã công khai của phiên (client gửi mã này lên để chọn phiên).
    private final String auctionId;
    // Khác auctionId công khai: khóa này không có getter, chỉ phiên biết.
    // Dùng làm "chìa" để giữ/hoàn/thanh toán tiền của đúng phiên này trong ví Bidder.
    private final UUID fundsKey = UUID.randomUUID();
    // Sản phẩm được đấu giá và người bán sở hữu nó. final: không đổi sau khi tạo.
    private final Item item;
    private final Seller seller;

    // Giá cao nhất hiện tại (ban đầu = giá khởi điểm của sản phẩm).
    private BigDecimal currentPrice;
    // Bước giá: lượt mới phải >= currentPrice + minimumIncrement.
    private final BigDecimal minimumIncrement;

    // Giờ mở nhận giá.
    private final LocalDateTime startTime;
    // Không còn final: Anti-sniping có thể gia hạn giờ kết thúc.
    // Mọi lần đọc/ghi endTime đều nằm trong bidLock.
    private LocalDateTime endTime;

    // ===== Anti-sniping =====
    // Lượt đặt giá rơi vào SNIPING_WINDOW cuối phiên thì phiên được kéo dài thêm
    // EXTENSION. Mục đích: không ai thắng được bằng cách đặt giá ở giây cuối cùng
    // khi người khác không còn kịp phản ứng.
    // [TIEU CHI 15 - Anti-sniping] Cửa sổ 30 giây cuối và thời gian gia hạn 30 giây.
    public static final Duration SNIPING_WINDOW = Duration.ofSeconds(30);
    public static final Duration EXTENSION = Duration.ofSeconds(30);
    // Mặc định tắt; người bán bật khi tạo phiên.
    private boolean antiSnipingEnabled;

    // ===== Auto-bidding =====
    // Hàng đợi ưu tiên: phần tử đứng đầu là cấu hình có giá tối đa cao nhất,
    // bằng nhau thì ai đăng ký trước đứng trước (xem AutoBid.compareTo).
    // [TIEU CHI 14 - Auto-Bidding] Hàng đợi ưu tiên các cấu hình tự động: hạn mức cao trước, bằng nhau thì ai đăng ký trước.
    private final PriorityQueue<AutoBid> autoBids = new PriorityQueue<>();
    // Số thứ tự đăng ký, dùng để phân xử khi hai người cùng giá tối đa.
    private long autoBidSequence;
    // Chặn vòng lặp vô hạn nếu có lỗi logic: tối đa ngần này lượt tự động mỗi lần.
    private static final int MAX_AUTO_BIDS_PER_ROUND = 1000;

    // Trạng thái hiện tại của phiên (OPEN/RUNNING/FINISHED/PAID/CANCELED).
    private AuctionStatus status;
    // Lượt đặt đang dẫn đầu; null nghĩa là chưa ai đặt giá.
    private Bid highestBid;

    // Toàn bộ các lượt đặt thành công, theo thứ tự thời gian (cho bảng lịch sử, biểu đồ).
    private final List<Bid> bidHistory = new ArrayList<>();

    // transient: không ghi observer ra file. Observer là giao diện/kết nối mạng
    // của lần chạy hiện tại, không serialize được và cũng vô nghĩa sau khi khởi
    // động lại. readObject() tạo lại danh sách rỗng.
    // [TIEU CHI 3 - Design Pattern] OBSERVER: danh sách người theo dõi phiên.
    private transient List<AuctionObserver> observers =
            new ArrayList<>();

    // Bảo vệ dữ liệu phiên khi nhiều luồng cùng truy cập.
    // Mỗi phiên một khóa riêng: hai phiên khác nhau đặt giá song song không chờ nhau.
    // [TIEU CHI 7 - Đồng thời] Khóa riêng của mỗi phiên: chặn hai luồng cùng đặt giá dựa trên giá cũ (race condition).
    private final ReentrantLock bidLock = new ReentrantLock();

    /*
     * CONSTRUCTOR - tạo một phiên mới ở trạng thái OPEN.
     * Nhận vào: sản phẩm, người bán, bước giá, giờ bắt đầu, giờ kết thúc.
     * Làm gì : kiểm tra từng tham số; hợp lệ thì gán vào trường, giá hiện tại
     *          bắt đầu bằng giá khởi điểm của sản phẩm, sinh auctionId ngẫu nhiên.
     * Ném lỗi: IllegalArgumentException nếu sản phẩm không hợp lệ, người bán null
     *          hoặc bị khóa, bước giá <= 0, thiếu thời gian, hoặc kết thúc <= bắt đầu.
     * Không cần khóa: đối tượng đang được tạo nên chưa luồng nào khác thấy nó.
     */
    public Auction(
            Item item,
            Seller seller,
            BigDecimal minimumIncrement,
            LocalDateTime startTime,
            LocalDateTime endTime) {

        // Sản phẩm phải tồn tại và có tên/giá hợp lệ.
        if (item == null || !item.isValid()) {
            throw new IllegalArgumentException(
                    "Sản phẩm không hợp lệ");
        }

        // Phải biết ai là người bán.
        if (seller == null) {
            throw new IllegalArgumentException(
                    "Người bán không được null");
        }

        // Người bán bị admin khóa thì không được mở phiên.
        if (!seller.isActive()) {
            throw new IllegalArgumentException(
                    "Tài khoản người bán đang bị khóa");
        }

        // signum() trả -1/0/1 theo dấu; <= 0 nghĩa là âm hoặc bằng 0.
        if (minimumIncrement == null
                || minimumIncrement.signum() <= 0) {
            throw new IllegalArgumentException(
                    "Bước giá phải lớn hơn 0");
        }

        if (startTime == null || endTime == null) {
            throw new IllegalArgumentException(
                    "Thời gian không được null");
        }

        // Giờ kết thúc phải nằm SAU giờ bắt đầu.
        if (!endTime.isAfter(startTime)) {
            throw new IllegalArgumentException(
                    "Thời gian kết thúc phải sau thời gian bắt đầu");
        }

        // Qua hết kiểm tra mới gán dữ liệu.
        this.auctionId = UUID.randomUUID().toString();
        this.item = item;
        this.seller = seller;
        this.currentPrice = item.getStartingPrice();
        this.minimumIncrement = minimumIncrement;
        this.startTime = startTime;
        this.endTime = endTime;
        this.status = AuctionStatus.OPEN;
    }

    /*
     * startAuction() - mở phiên bằng tay: OPEN -> RUNNING.
     * (Bình thường đồng hồ updateTime() tự mở; hàm này dùng cho test/gọi trực tiếp.)
     * Làm gì : kiểm tra đang OPEN và đang trong khung giờ; đổi sản phẩm sang
     *          IN_AUCTION, phiên sang RUNNING; báo observer "đổi trạng thái".
     * Trả về : không.
     * Ném lỗi: AuctionStateException nếu không ở OPEN, chưa tới giờ, hoặc đã hết giờ.
     */
    public void startAuction() {
        List<AuctionObserver> listeners;

        bidLock.lock();

        try {
            if (status != AuctionStatus.OPEN) {
                throw new AuctionStateException(
                        "Chỉ bắt đầu được phiên OPEN");
            }

            LocalDateTime now = LocalDateTime.now();

            if (now.isBefore(startTime)) {
                throw new AuctionStateException(
                        "Chưa đến thời gian bắt đầu");
            }

            if (!now.isBefore(endTime)) {
                throw new AuctionStateException(
                        "Đã hết thời gian tổ chức phiên");
            }

            item.setStatus(ItemStatus.IN_AUCTION);
            status = AuctionStatus.RUNNING;
            // Chụp bản sao danh sách observer TRONG khóa, dùng SAU khi mở khóa.
            listeners = List.copyOf(observers);

        } finally {
            // finally luôn chạy, kể cả khi ở trên ném lỗi -> không bao giờ quên mở khóa.
            bidLock.unlock();
        }

        // Báo ngoài khóa: observer chậm (gửi mạng) không làm luồng khác phải chờ.
        notifyObservers(
                listeners,
                observer -> observer.onAuctionStatusChanged(
                        this,
                        AuctionStatus.OPEN,
                        AuctionStatus.RUNNING));
    }

    /*
     * placeBid() - HÀM QUAN TRỌNG NHẤT: một người mua đặt giá.
     * Nhận vào: bidder (người đặt, server lấy từ tài khoản đã đăng nhập),
     *           amount (số tiền muốn đặt).
     * Làm gì : trong bidLock: kiểm tra người đặt -> kiểm tra phiên -> kiểm tra số
     *          tiền -> giữ tiền + ghi lượt đặt -> cho auto-bid của người khác đáp
     *          lại. Mở khóa rồi mới báo observer từng lượt mới (để server broadcast).
     * Trả về : true khi đặt thành công (thất bại thì ném lỗi, không trả false).
     * Ném lỗi: InvalidBidException (người đặt/số tiền sai), AuctionStateException
     *          (phiên không RUNNING hoặc ngoài giờ), InsufficientFundsException (thiếu tiền).
     *          Khi ném lỗi, phiên và ví KHÔNG bị thay đổi gì.
     * Đa luồng: cả chuỗi kiểm tra -> giữ tiền -> ghi nhận nằm trong bidLock nên
     *          hai luồng không thể cùng dùng một giá cũ (chống race condition/lost update).
     * Hàm chỉ điều phối; từng bước nằm trong một hàm private bên dưới.
     */
    // [TIEU CHI 5 - Chức năng đấu giá] ĐẶT GIÁ - hàm chính của chức năng đấu giá.
    // [TIEU CHI 7 - Đồng thời] lock -> kiểm tra -> giữ tiền -> ghi -> unlock trong finally -> báo observer ngoài khóa.
    // [TIEU CHI 6 - Xử lý lỗi & ngoại lệ] Ném InvalidBidException / AuctionStateException / InsufficientFundsException khi không hợp lệ.
    public boolean placeBid(Bidder bidder, BigDecimal amount) {
        // Một lượt đặt tay có thể kéo theo nhiều lượt đặt tự động (auto-bid).
        // Gom tất cả vào danh sách để thông báo sau khi bỏ khóa.
        List<Bid> newBids = new ArrayList<>();
        List<AuctionObserver> listeners;

        bidLock.lock();

        try {
            // Bước 1-3: kiểm tra. Hàm nào thấy sai thì ném lỗi và dừng ở đây.
            validateBidder(bidder);
            validateAuctionAcceptsBids();
            validateAmount(amount);

            // Bước 4: giữ tiền + cập nhật giá/người dẫn đầu/lịch sử.
            newBids.add(recordBid(bidder, amount));
            // Bước 5: người khác có cấu hình auto-bid sẽ tự trả giá lại (nếu còn hạn mức).
            resolveAutoBids(newBids);

            listeners = List.copyOf(observers);

        } finally {
            bidLock.unlock();
        }

        // Gửi thông báo ngoài vùng khóa, đúng thứ tự các lượt đã xảy ra.
        notifyNewBids(listeners, newBids);

        return true;
    }

    /*
     * recordBid() - ghi nhận một lượt đặt giá đã qua kiểm tra người đặt/trạng thái/số tiền.
     * Nhận vào: người đặt và số tiền.
     * Làm gì : tạo Bid, giữ tiền trong ví (moveReservedFunds), rồi mới cập nhật
     *          highestBid, currentPrice, bidHistory; cuối cùng xét anti-sniping.
     * Trả về : đối tượng Bid vừa tạo (để báo cho observer).
     * Phải được gọi khi đang giữ bidLock. Dùng chung cho đặt tay và auto-bid.
     * Thứ tự: giữ tiền trước, ghi giá sau. Thiếu tiền thì ném lỗi ngay ở bước
     * giữ tiền, phiên chưa bị đổi gì.
     */
    private Bid recordBid(Bidder bidder, BigDecimal amount) {
        Bid newBid = new Bid(bidder, amount);
        moveReservedFunds(bidder, amount);

        // Chỉ ghi nhận người dẫn đầu sau khi thao tác tiền thành công.
        highestBid = newBid;
        currentPrice = amount;
        bidHistory.add(newBid);

        applyAntiSniping();
        return newBid;
    }

    /*
     * applyAntiSniping() - gia hạn phiên nếu có người đặt giá phút chót.
     * Làm gì : nếu tính năng đang bật và phiên còn <= SNIPING_WINDOW (30 giây)
     *          thì cộng thêm EXTENSION (30 giây) vào endTime.
     * Trả về : không. Giờ mới được gửi cho client qua thông báo lượt đặt giá.
     * So bằng Duration (đến từng nano giây) chứ không cắt về giây, để lượt đặt
     * ở 0,8 giây cuối vẫn được gia hạn.
     * Gọi trong bidLock nên không chạy xen với đồng hồ đóng phiên.
     */
    // [TIEU CHI 15 - Anti-sniping] Đặt giá trong 30 giây cuối -> endTime cộng thêm 30 giây.
    private void applyAntiSniping() {
        if (!antiSnipingEnabled) {
            return;
        }

        // Thời gian còn lại = endTime - bây giờ.
        Duration remaining = Duration.between(LocalDateTime.now(), endTime);

        // Chưa hết giờ (không âm) VÀ còn <= 30 giây -> gia hạn.
        if (!remaining.isNegative()
                && remaining.compareTo(SNIPING_WINDOW) <= 0) {
            endTime = endTime.plus(EXTENSION);
            LOGGER.info(() -> "Anti-sniping: phiên " + auctionId
                    + " được gia hạn tới " + endTime);
        }
    }

    /*
     * validateBidder() - kiểm tra NGƯỜI ĐẶT.
     * Người đặt phải tồn tại, chưa bị khóa và không phải người bán của phiên.
     * Trả về: không (hợp lệ thì im lặng đi tiếp). Sai thì ném InvalidBidException.
     */
    // [TIEU CHI 6 - Xử lý lỗi & ngoại lệ] Ném InvalidBidException: người đặt null, bị khóa, hoặc là người bán.
    private void validateBidder(Bidder bidder) {
        if (bidder == null) {
            throw new InvalidBidException(
                    "Người đặt giá không được null");
        }

        if (!bidder.isActive()) {
            throw new InvalidBidException(
                    "Tài khoản người đặt giá đang bị khóa");
        }

        // So theo id (String) bằng equals(): người bán không được tự đẩy giá hàng mình.
        if (seller.getId().equals(bidder.getId())) {
            throw new InvalidBidException(
                    "Không được đặt giá sản phẩm của chính mình");
        }
    }

    /*
     * validateAuctionAcceptsBids() - kiểm tra PHIÊN có đang nhận giá không.
     * Phiên phải đang RUNNING và còn trong khoảng thời gian nhận giá.
     * Trả về: không. Sai thì ném AuctionStateException.
     */
    // [TIEU CHI 6 - Xử lý lỗi & ngoại lệ] Ném AuctionStateException: phiên không RUNNING hoặc ngoài giờ.
    private void validateAuctionAcceptsBids() {
        if (status != AuctionStatus.RUNNING) {
            throw new AuctionStateException(
                    "Phiên không ở trạng thái RUNNING");
        }

        LocalDateTime now = LocalDateTime.now();

        // Kiểm tra cả giờ: đồng hồ chạy 100 ms/lần, có thể đã quá endTime mà
        // trạng thái chưa kịp chuyển sang FINISHED.
        if (now.isBefore(startTime)
                || !now.isBefore(endTime)) {
            throw new AuctionStateException(
                    "Ngoài thời gian đặt giá");
        }
    }

    /*
     * validateAmount() - kiểm tra SỐ TIỀN.
     * Số tiền phải dương và đạt tối thiểu giá hiện tại + bước giá.
     * Trả về: không. Sai thì ném InvalidBidException (kèm mức tối thiểu để client hiển thị).
     */
    // [TIEU CHI 6 - Xử lý lỗi & ngoại lệ] Ném InvalidBidException: giá thấp hơn giá hiện tại + bước giá.
    private void validateAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new InvalidBidException(
                    "Giá đặt phải lớn hơn 0");
        }

        // Quy tắc của nhóm: áp dụng bước giá từ cả lượt đặt đầu tiên.
        BigDecimal minimumAmount = currentPrice.add(minimumIncrement);

        // compareTo trả số âm nếu amount < minimumAmount. Không dùng equals với
        // BigDecimal vì 5.0 và 5.00 bị coi là khác nhau.
        if (amount.compareTo(minimumAmount) < 0) {
            throw new InvalidBidException(
                    "Giá đặt tối thiểu là " + minimumAmount);
        }
    }

    /*
     * moveReservedFunds() - chuyển "tiền bị giữ" sang người dẫn đầu mới.
     * Làm gì : giữ tiền của người đặt mới và hoàn tiền cho người dẫn đầu cũ.
     * Trả về : không.
     * Ném lỗi: InsufficientFundsException (từ ví) nếu không đủ tiền khả dụng;
     *          InvalidBidException nếu dùng bản sao tài khoản thay vì đối tượng thật.
     * Thiếu tiền thì reserveForAuction() ném InsufficientFundsException trước khi
     * đổi bất kỳ số dư nào, nên phiên và các ví không bị sửa dở dang.
     */
    private void moveReservedFunds(Bidder bidder, BigDecimal amount) {
        // Người đang dẫn đầu trước lượt này (null nếu chưa ai đặt).
        Bidder previousLeader =
                highestBid == null ? null : highestBid.getBidder();

        // Một thứ tự khóa chung cho các phiên đổi tiền giữa nhiều bidder.
        // Ví: synchronized từng đối tượng. Phiên: ReentrantLock.
        // Thứ tự luôn là: bidLock -> Bidder.class -> ví bidder -> (ví người cũ bên trong)
        // nên hai luồng không bao giờ khóa chéo nhau -> không deadlock.
        // [TIEU CHI 7 - Đồng thời] Thứ tự khóa cố định bidLock -> Bidder.class -> ví: tránh deadlock khi chuyển tiền giữa 2 bidder.
        synchronized (Bidder.class) {
            synchronized (bidder) {
                // Cùng id nhưng khác đối tượng = bản sao cũ (ví dụ đọc từ file): từ chối,
                // vì giữ tiền trên bản sao thì ví thật không thay đổi.
                if (previousLeader != null && previousLeader != bidder
                        && previousLeader.getId().equals(bidder.getId())) {
                    throw new InvalidBidException(
                            "Hãy dùng đúng đối tượng tài khoản đã đăng nhập");
                }
                // reserveForAuction tự tính phần tăng thêm cho chính phiên này.
                bidder.reserveForAuction(fundsKey, amount);
                if (previousLeader != null && previousLeader != bidder) {
                    // Chỉ giải phóng tiền của phiên này; tiền phiên khác giữ nguyên.
                    previousLeader.releaseAuctionFunds(fundsKey);
                }
            }
        }
    }

    /*
     * finishAuction() - kết thúc phiên bằng tay: RUNNING -> FINISHED.
     * (Bình thường đồng hồ updateTime() tự kết thúc; hàm này cho test/gọi trực tiếp.)
     * Làm gì : không ai đặt thì sản phẩm thành UNSOLD; xóa các auto-bid;
     *          tiền của người thắng VẪN bị giữ để chờ thanh toán.
     *          Báo observer 2 việc: đổi trạng thái và "phiên kết thúc, người thắng là ai".
     * Trả về : không.
     * Ném lỗi: AuctionStateException nếu phiên không RUNNING hoặc chưa tới endTime.
     */
    // [TIEU CHI 5 - Chức năng đấu giá] Kết thúc phiên, chốt người thắng.
    public void finishAuction() {
        Bidder winner;
        List<AuctionObserver> listeners;

        bidLock.lock();

        try {
            if (status != AuctionStatus.RUNNING) {
                throw new AuctionStateException(
                        "Chỉ kết thúc được phiên RUNNING");
            }

            if (LocalDateTime.now().isBefore(endTime)) {
                throw new AuctionStateException(
                        "Chưa đến thời gian kết thúc");
            }

            if (highestBid == null) {
                item.setStatus(ItemStatus.UNSOLD);
            }
            status = AuctionStatus.FINISHED;
            // Phiên đóng thì các cấu hình tự động không còn ý nghĩa.
            autoBids.clear();

            winner = highestBid == null
                    ? null
                    : highestBid.getBidder();

            // Giữ nguyên tiền của người thắng để chờ thanh toán.
            listeners = List.copyOf(observers);

        } finally {
            bidLock.unlock();
        }

        notifyObservers(
                listeners,
                observer -> observer.onAuctionStatusChanged(
                        this,
                        AuctionStatus.RUNNING,
                        AuctionStatus.FINISHED));

        notifyObservers(
                listeners,
                observer -> observer.onAuctionEnded(this, winner));
    }

    /*
     * payAuction() - người thắng thanh toán: FINISHED -> PAID.
     * Nhận vào: payer (người bấm "Thanh toán").
     * Làm gì : kiểm tra phiên FINISHED, có người thắng, payer đúng là người thắng
     *          và chưa bị khóa; rồi trừ tiền đã giữ của người thắng, cộng cho
     *          người bán; sản phẩm thành SOLD; báo observer.
     * Trả về : không.
     * Ném lỗi: AuctionStateException (sai trạng thái/không có người thắng),
     *          IllegalArgumentException (không phải người thắng),
     *          IllegalStateException (tài khoản bị khóa).
     * Thanh toán 2 lần bị chặn vì lần 2 trạng thái đã là PAID.
     */
    // [TIEU CHI 5 - Chức năng đấu giá] Người thắng thanh toán, tiền chuyển cho người bán.
    public void payAuction(Bidder payer) {
        List<AuctionObserver> listeners;

        bidLock.lock();

        try {
            if (status != AuctionStatus.FINISHED) {
                throw new AuctionStateException(
                        "Chỉ thanh toán được phiên FINISHED");
            }

            if (highestBid == null) {
                throw new AuctionStateException(
                        "Phiên không có người thắng");
            }

            Bidder winner = highestBid.getBidder();

            /*
             * Kiểm tra người thanh toán có đúng là người thắng không.
             *
             * Trước đây dùng (payer != winner): toán tử != trên đối tượng chỉ
             * so ĐỊA CHỈ trong bộ nhớ, tức hai biến có trỏ tới cùng một đối
             * tượng hay không. Khi dữ liệu được đọc lại từ file hoặc nhận qua
             * mạng, Java tạo ra đối tượng MỚI có nội dung giống hệt nhưng địa
             * chỉ khác, nên chính người thắng cũng bị từ chối.
             *
             * Bây giờ so theo mã người dùng (getId()): mỗi tài khoản có một mã
             * duy nhất do Entity cấp, nên cùng mã nghĩa là cùng một người.
             * Dùng equals() vì mã là String; == trên String cũng chỉ so địa chỉ.
             * Gọi winner.getId().equals(...) (winner chắc chắn khác null) để
             * không bị NullPointerException.
             */
            if (payer == null
                    || !winner.getId().equals(payer.getId())) {
                throw new IllegalArgumentException(
                        "Chỉ người thắng được thanh toán");
            }

            // Từ đây trở xuống chỉ dùng winner, không dùng payer: winner là đối
            // tượng phiên đang giữ nên trạng thái khóa và số dư của nó mới là
            // dữ liệu thật. payer có thể là bản sao đã cũ.
            if (!winner.isActive()) {
                throw new IllegalStateException(
                        "Tài khoản đang bị khóa");
            }

            BigDecimal payment = highestBid.getAmount();

            /*
             * Giữ thứ tự khóa:
             * phiên -> bidder -> seller.
             *
             * Các phương thức số dư trong Bidder và Seller
             * phải được khai báo synchronized.
             */
            // [TIEU CHI 7 - Đồng thời] Khóa ví người thắng rồi ví người bán trong lúc chuyển tiền.
            synchronized (winner) {
                synchronized (seller) {
                    // Khóa cả hai ví trong lúc chuyển tiền. Các getter/withdraw
                    // synchronized trên chúng phải chờ thao tác này hoàn tất.
                    winner.payAuctionFunds(fundsKey, payment);
                    seller.deposit(payment);

                    item.setStatus(ItemStatus.SOLD);
                    status = AuctionStatus.PAID;
                }
            }

            listeners = List.copyOf(observers);

        } finally {
            bidLock.unlock();
        }

        notifyObservers(
                listeners,
                observer -> observer.onAuctionStatusChanged(
                        this,
                        AuctionStatus.FINISHED,
                        AuctionStatus.PAID));
    }

    /*
     * cancelAuction(User actor) - hủy phiên CÓ kiểm tra quyền (hàm public).
     * Nhận vào: actor - người yêu cầu hủy.
     * Làm gì : chỉ cho người bán sở hữu phiên hoặc admin (đang hoạt động) hủy;
     *          qua kiểm tra thì gọi cancelAuction() private bên dưới.
     * Trả về : không. Không đủ quyền thì ném IllegalArgumentException.
     * Overload có kiểm tra quyền cho giao diện: seller sở hữu phiên hoặc admin.
     * Hàm hủy nội bộ chỉ được gọi sau khi kiểm tra quyền của người yêu cầu.
     */
    // [TIEU CHI 5 - Chức năng đấu giá] Hủy phiên (người bán sở hữu hoặc admin), hoàn tiền đang giữ.
    public void cancelAuction(User actor) {
        /*
         * Ba điều kiện bị từ chối:
         * 1. actor == null: không biết ai yêu cầu.
         * 2. Tài khoản của actor đang bị khóa.
         * 3. actor không phải Admin VÀ cũng không phải người bán của phiên.
         *
         * Điều kiện 3 so theo mã người dùng (getId()) thay vì (actor != seller).
         * Lý do giống payAuction(): != chỉ so địa chỉ đối tượng, nên bản sao
         * của đúng người bán (đọc từ file/nhận qua mạng) sẽ bị từ chối sai.
         * instanceof Admin kiểm tra kiểu thật của đối tượng lúc chạy.
         */
        if (actor == null || !actor.isActive()
                || (!(actor instanceof Admin)
                    && !seller.getId().equals(actor.getId()))) {
            throw new IllegalArgumentException("Chỉ người bán sở hữu phiên hoặc admin được hủy");
        }
        cancelAuction();
    }

    /*
     * updateTime() - "nhịp đồng hồ" của phiên.
     * Ai gọi : luồng nền "auction-clock" của AuctionManager, mỗi 100 ms một lần.
     * Làm gì : so giờ hiện tại với startTime/endTime và tự chuyển trạng thái:
     *          - OPEN mà đã quá endTime     -> CANCELED (bỏ lỡ cả phiên)
     *          - OPEN và đã tới startTime   -> RUNNING  (mở nhận giá)
     *          - RUNNING và đã tới endTime  -> FINISHED (chốt người thắng)
     *          - còn lại: không làm gì, return luôn.
     *          Có đổi trạng thái thì báo observer (đổi trạng thái, và nếu FINISHED
     *          thì báo thêm "kết thúc + người thắng").
     * Trả về : không.
     * Đồng hồ gọi định kỳ. Không giữ khóa khi gửi thông báo Observer.
     */
    // [TIEU CHI 5 - Chức năng đấu giá] Tự chuyển OPEN -> RUNNING -> FINISHED theo giờ.
    // [TIEU CHI 7 - Đồng thời] Được gọi từ luồng đồng hồ 'auction-clock', song song với các luồng đặt giá.
    public void updateTime() {
        AuctionStatus oldStatus;
        AuctionStatus newStatus;
        Bidder winner = null;
        List<AuctionObserver> listeners;
        bidLock.lock();
        try {
            LocalDateTime now = LocalDateTime.now();
            oldStatus = status;
            // Phiên OPEN bị bỏ lỡ cả khoảng thời gian thì hủy, không cho bắt đầu muộn.
            if (status == AuctionStatus.OPEN && !now.isBefore(endTime)) {
                item.setStatus(ItemStatus.CANCELED);
                status = AuctionStatus.CANCELED;
            // Đến giờ bắt đầu: mở nhận giá.
            } else if (status == AuctionStatus.OPEN && !now.isBefore(startTime)) {
                item.setStatus(ItemStatus.IN_AUCTION);
                status = AuctionStatus.RUNNING;
            // Hết giờ: ngừng nhận giá. Có người thắng thì giữ tiền chờ thanh toán.
            } else if (status == AuctionStatus.RUNNING && !now.isBefore(endTime)) {
                status = AuctionStatus.FINISHED;
                autoBids.clear();
                winner = highestBid == null ? null : highestBid.getBidder();
                if (winner == null) {
                    item.setStatus(ItemStatus.UNSOLD);
                }
            } else {
                // Không có gì thay đổi: thoát (finally vẫn mở khóa).
                return;
            }
            newStatus = status;
            listeners = List.copyOf(observers);
        } finally {
            bidLock.unlock();
        }
        notifyObservers(listeners, o -> o.onAuctionStatusChanged(this, oldStatus, newStatus));
        // Dùng biến cục bộ để callback biết kết quả của lần chuyển trạng thái này.
        // (Lambda chỉ dùng được biến "effectively final", nên chép winner sang result.)
        if (newStatus == AuctionStatus.FINISHED) {
            Bidder result = winner;
            notifyObservers(listeners, o -> o.onAuctionEnded(this, result));
        }
    }

    /*
     * cancelAuction() private - thực hiện việc hủy (đã kiểm tra quyền ở hàm public).
     * Làm gì : OPEN/RUNNING/FINISHED (có người thắng) -> CANCELED; hoàn tiền đang
     *          giữ cho người dẫn đầu; sản phẩm thành CANCELED; xóa auto-bid; báo observer.
     * Trả về : không.
     * Ném lỗi: AuctionStateException nếu phiên đã PAID/CANCELED, hoặc đã FINISHED
     *          mà không ai đặt (phiên đó đã xong, sản phẩm có thể đang được đăng lại).
     */
    private void cancelAuction() {
        AuctionStatus oldStatus;
        List<AuctionObserver> listeners;

        bidLock.lock();

        try {
            if (status == AuctionStatus.PAID
                    || status == AuctionStatus.CANCELED) {
                throw new AuctionStateException(
                        "Không thể hủy phiên đã thanh toán hoặc đã hủy");
            }

            // Phiên không ai đặt đã giải quyết xong; sản phẩm có thể
            // được đăng lại. Không để phiên cũ sửa sản phẩm lần nữa.
            if (status == AuctionStatus.FINISHED && highestBid == null) {
                throw new AuctionStateException(
                        "Phiên đã kết thúc mà không có người đặt giá");
            }

            oldStatus = status;

            if (highestBid != null) {
                // Hoàn khoản tiền phiên đang giữ.
                highestBid.getBidder()
                        .releaseAuctionFunds(fundsKey);
            }

            item.setStatus(ItemStatus.CANCELED);
            status = AuctionStatus.CANCELED;
            autoBids.clear();
            listeners = List.copyOf(observers);

        } finally {
            bidLock.unlock();
        }

        notifyObservers(
                listeners,
                observer -> observer.onAuctionStatusChanged(
                        this,
                        oldStatus,
                        AuctionStatus.CANCELED));
    }

    // ===================== AUTO-BIDDING =====================

    /*
     * registerAutoBid() - bật (hoặc thay) đấu giá tự động cho một người mua.
     * Nhận vào:
     * - maxBid: số tiền tối đa người mua chấp nhận trả.
     * - increment: mỗi lần tự trả giá thì cộng thêm bao nhiêu. Nếu nhỏ hơn bước
     *   giá của phiên thì dùng bước giá của phiên.
     * Làm gì : kiểm tra như đặt giá thường + kiểm tra maxBid/increment; xóa cấu hình
     *          cũ của người này (nếu có), thêm cấu hình mới vào hàng đợi ưu tiên.
     * Đăng ký xong, hệ thống chạy ngay một vòng: nếu người này chưa dẫn đầu và
     * hạn mức còn đủ, họ được đặt giá tự động luôn.
     * Trả về : true nếu cấu hình còn hiệu lực sau vòng đó (chưa bị loại vì hết
     * hạn mức hoặc thiếu tiền).
     * Ném lỗi: InvalidBidException / AuctionStateException như placeBid.
     */
    // [TIEU CHI 14 - Auto-Bidding] Bật đấu giá tự động: người mua đặt giá tối đa và bước tự động.
    public boolean registerAutoBid(
            Bidder bidder,
            BigDecimal maxBid,
            BigDecimal increment) {

        List<Bid> newBids = new ArrayList<>();
        List<AuctionObserver> listeners;
        boolean stillActive;

        bidLock.lock();

        try {
            validateBidder(bidder);
            validateAuctionAcceptsBids();

            if (maxBid == null || maxBid.signum() <= 0) {
                throw new InvalidBidException(
                        "Giá tối đa phải lớn hơn 0");
            }

            if (increment == null || increment.signum() <= 0) {
                throw new InvalidBidException(
                        "Bước tự động phải lớn hơn 0");
            }

            // Đang dẫn đầu thì hạn mức chỉ cần >= giá hiện tại;
            // chưa dẫn đầu thì phải đủ để vượt (giá hiện tại + bước giá).
            boolean leading = isLeader(bidder);
            BigDecimal needed = leading
                    ? currentPrice
                    : currentPrice.add(minimumIncrement);

            if (maxBid.compareTo(needed) < 0) {
                throw new InvalidBidException(
                        "Giá tối đa phải từ " + needed + " trở lên");
            }

            // Mỗi người chỉ có một cấu hình cho mỗi phiên: xóa cái cũ (nếu có).
            removeAutoBidOf(bidder.getId());
            // autoBidSequence++ : lấy số thứ tự hiện tại rồi tăng lên 1 cho người sau.
            autoBids.add(new AutoBid(bidder, maxBid, increment, autoBidSequence++));

            resolveAutoBids(newBids);
            stillActive = findAutoBid(bidder.getId()) != null;
            listeners = List.copyOf(observers);

        } finally {
            bidLock.unlock();
        }

        notifyNewBids(listeners, newBids);
        return stillActive;
    }

    /*
     * cancelAutoBid() - tắt đấu giá tự động của một người mua.
     * Trả về: true nếu đã xóa được; false nếu người này chưa đăng ký.
     */
    public boolean cancelAutoBid(String bidderId) {
        bidLock.lock();

        try {
            return removeAutoBidOf(bidderId);
        } finally {
            bidLock.unlock();
        }
    }

    /*
     * getAutoBidMax() - xem hạn mức auto-bid của một người mua.
     * Trả về: giá tối đa đang cấu hình, hoặc null nếu người đó không bật auto-bid.
     * (Giao diện dùng để hiện "Đang tự động tới ... đ".)
     */
    public BigDecimal getAutoBidMax(String bidderId) {
        bidLock.lock();

        try {
            AutoBid autoBid = findAutoBid(bidderId);
            return autoBid == null ? null : autoBid.maxBid;
        } finally {
            bidLock.unlock();
        }
    }

    /*
     * resolveAutoBids() - cho các cấu hình auto-bid tự đáp trả cho tới khi ổn định.
     * Nhận vào: newBids - danh sách để GHI THÊM các lượt tự động vừa tạo.
     * Trả về : không (kết quả nằm trong newBids và trạng thái phiên).
     * Gọi khi đang giữ bidLock. Cách làm giống "đấu giá ủy
     * quyền" (proxy bidding): mỗi người cho hệ thống biết giá tối đa, hệ thống
     * chỉ trả vừa đủ để dẫn đầu.
     *
     * Mỗi bước lấy "ứng viên": cấu hình có giá tối đa cao nhất mà KHÔNG phải của
     * người đang dẫn đầu (thứ tự lấy từ hàng đợi ưu tiên). Sau đó so với cấu hình
     * của người đang dẫn đầu (nếu người đó cũng bật auto-bid):
     *
     * 1. Người dẫn đầu không có auto-bid, hoặc ứng viên có hạn mức CAO HƠN:
     *    ứng viên đặt mức vừa vượt hạn mức của người dẫn đầu
     *    (hạn mức đó + bước của ứng viên), không quá hạn mức của chính mình.
     *    Không có đối thủ tự động thì chỉ đặt giá hiện tại + bước.
     * 2. Ứng viên có hạn mức THẤP HƠN HOẶC BẰNG người dẫn đầu: ứng viên không
     *    thể thắng nên bị loại; người dẫn đầu được nâng giá lên đúng mức cạnh
     *    tranh (bằng hạn mức ứng viên nếu hai hạn mức bằng nhau, ngược lại là
     *    hạn mức ứng viên + bước của người dẫn đầu). Vì vậy khi hai người cùng
     *    hạn mức, ai đăng ký trước (đang dẫn đầu) thắng.
     *
     * Cấu hình hết hạn mức hoặc ví không đủ tiền bị loại khỏi hàng đợi: giá chỉ
     * tăng nên chúng không bao giờ dùng lại được.
     *
     * Ví dụ: giá 10tr, bước 1tr. A auto tối đa 15tr, B auto tối đa 20tr.
     * -> Ứng viên B (cao nhất, không dẫn đầu) đặt 15tr + 1tr = 16tr, A bị loại.
     */
    // [TIEU CHI 14 - Auto-Bidding] Thuật toán proxy bidding: các cấu hình tự trả giá cho tới khi ổn định (tối đa 1000 vòng).
    private void resolveAutoBids(List<Bid> newBids) {
        for (int round = 0; round < MAX_AUTO_BIDS_PER_ROUND; round++) {
            AutoBid candidate = nextAutoBidder();

            // Không còn ai muốn/được trả giá: dừng.
            if (candidate == null) {
                return;
            }

            // Cấu hình auto-bid của người đang dẫn đầu (null nếu họ đặt tay).
            AutoBid leaderAuto = highestBid == null
                    ? null
                    : findAutoBid(highestBid.getBidder().getId());
            // Mức thấp nhất được phép đặt ở lượt tới.
            BigDecimal minimumNext = currentPrice.add(minimumIncrement);

            if (leaderAuto == null
                    || candidate.maxBid.compareTo(leaderAuto.maxBid) > 0) {
                // Trường hợp 1: ứng viên vượt lên.
                // amount = min(base + bước, hạn mức ứng viên), nhưng không dưới minimumNext.
                BigDecimal base = leaderAuto == null ? currentPrice : leaderAuto.maxBid;
                BigDecimal amount = base.add(candidate.step(minimumIncrement))
                        .min(candidate.maxBid)
                        .max(minimumNext);
                placeAutoBid(candidate, amount, newBids);
            } else {
                // Trường hợp 2: người dẫn đầu giữ được vị trí.
                autoBids.remove(candidate);
                BigDecimal target = candidate.maxBid.compareTo(leaderAuto.maxBid) == 0
                        ? leaderAuto.maxBid
                        : candidate.maxBid.add(leaderAuto.step(minimumIncrement))
                                .min(leaderAuto.maxBid);

                if (target.compareTo(minimumNext) >= 0) {
                    placeAutoBid(leaderAuto, target, newBids);
                }
            }
        }
    }

    /*
     * placeAutoBid() - đặt giá thay cho một cấu hình auto-bid.
     * Làm gì : gọi recordBid như một lượt đặt thường; thành công thì thêm vào newBids.
     *          Ví không đủ tiền (hoặc lượt không hợp lệ) thì loại cấu hình đó,
     *          KHÔNG ném lỗi ra ngoài (người đang đặt tay không bị ảnh hưởng).
     * Trả về : không.
     */
    private void placeAutoBid(AutoBid autoBid, BigDecimal amount, List<Bid> newBids) {
        try {
            newBids.add(recordBid(autoBid.bidder, amount));
        } catch (InsufficientFundsException | InvalidBidException error) {
            autoBids.remove(autoBid);
        }
    }

    /*
     * nextAutoBidder() - chọn cấu hình được quyền trả giá tiếp theo.
     * Làm gì : duyệt các cấu hình theo thứ tự ưu tiên (hạn mức cao trước), bỏ qua
     *          người đang dẫn đầu, loại luôn cấu hình của người bị khóa hoặc hạn
     *          mức không còn đủ để vượt giá hiện tại.
     * Trả về : cấu hình đầu tiên còn hợp lệ, hoặc null nếu không còn ai.
     */
    private AutoBid nextAutoBidder() {
        BigDecimal minimumNext = currentPrice.add(minimumIncrement);
        List<AutoBid> ordered = new ArrayList<>(autoBids);
        // Sao chép rồi sắp xếp: duyệt PriorityQueue trực tiếp không theo thứ tự.
        // sort(null) = sắp theo compareTo của AutoBid. Duyệt trên bản sao nên xóa
        // khỏi autoBids trong vòng lặp không gây ConcurrentModificationException.
        ordered.sort(null);

        for (AutoBid autoBid : ordered) {
            if (isLeader(autoBid.bidder)) {
                continue;
            }

            if (!autoBid.bidder.isActive()
                    || autoBid.maxBid.compareTo(minimumNext) < 0) {
                autoBids.remove(autoBid);
                continue;
            }

            return autoBid;
        }

        return null;
    }

    // isLeader() - trả true nếu bidder đang là người dẫn đầu phiên (so theo id).
    private boolean isLeader(Bidder bidder) {
        return highestBid != null
                && highestBid.getBidder().getId().equals(bidder.getId());
    }

    // findAutoBid() - tìm cấu hình auto-bid theo mã người mua; không có thì trả null.
    private AutoBid findAutoBid(String bidderId) {
        for (AutoBid autoBid : autoBids) {
            if (autoBid.bidder.getId().equals(bidderId)) {
                return autoBid;
            }
        }

        return null;
    }

    // removeAutoBidOf() - xóa cấu hình của một người mua; trả true nếu có cái để xóa.
    private boolean removeAutoBidOf(String bidderId) {
        AutoBid existing = findAutoBid(bidderId);
        return existing != null && autoBids.remove(existing);
    }

    /*
     * AutoBid - một cấu hình đấu giá tự động (lớp lồng, chỉ Auction dùng).
     * Lưu: ai (bidder), trả tối đa bao nhiêu (maxBid), mỗi lần cộng bao nhiêu
     * (increment), đăng ký thứ mấy (sequence).
     * implements Comparable để PriorityQueue tự sắp xếp: giá tối đa cao hơn đứng
     * trước; bằng nhau thì sequence nhỏ hơn (đăng ký sớm hơn) đứng trước.
     * Serializable để lưu cùng phiên ra file.
     */
    private static final class AutoBid
            implements Comparable<AutoBid>, Serializable {
        private static final long serialVersionUID = 1L;

        private final Bidder bidder;
        private final BigDecimal maxBid;
        private final BigDecimal increment;
        private final long sequence;

        // Constructor: chỉ gán giá trị; kiểm tra đã làm trong registerAutoBid().
        private AutoBid(
                Bidder bidder,
                BigDecimal maxBid,
                BigDecimal increment,
                long sequence) {
            this.bidder = bidder;
            this.maxBid = maxBid;
            this.increment = increment;
            this.sequence = sequence;
        }

        // Bước tự động thực tế: không nhỏ hơn bước giá của phiên.
        // Trả về: số lớn hơn giữa increment của người mua và bước giá của phiên.
        private BigDecimal step(BigDecimal minimumIncrement) {
            return increment.max(minimumIncrement);
        }

        /*
         * compareTo() - quy tắc xếp hàng trong PriorityQueue.
         * Trả về số ÂM nếu this đứng TRƯỚC other.
         * - other.maxBid.compareTo(this.maxBid): đảo thứ tự -> hạn mức CAO đứng trước.
         * - Bằng nhau thì so sequence: đăng ký SỚM hơn đứng trước.
         */
        // [TIEU CHI 14 - Auto-Bidding] Quy tắc xếp hàng trong PriorityQueue.
        @Override
        public int compareTo(AutoBid other) {
            int byMax = other.maxBid.compareTo(this.maxBid);
            return byMax != 0 ? byMax : Long.compare(this.sequence, other.sequence);
        }
    }

    /*
     * notifyNewBids() - báo onNewBid cho từng lượt mới, ngoài vùng khóa.
     * Một lượt đặt tay + các lượt auto-bid kéo theo được báo đúng thứ tự xảy ra.
     */
    private void notifyNewBids(List<AuctionObserver> listeners, List<Bid> newBids) {
        for (Bid bid : newBids) {
            notifyObservers(listeners, observer -> observer.onNewBid(this, bid));
        }
    }

    /*
     * addObserver() - đăng ký một observer nhận sự kiện của phiên (mẫu Observer).
     * Ai gọi: AuctionServer.attachAuction() đăng ký AuctionNetworkBroadcaster.
     * Làm gì: thêm vào danh sách nếu chưa có (không thêm trùng).
     * Ném lỗi: IllegalArgumentException nếu observer null.
     */
    // [TIEU CHI 3 - Design Pattern] OBSERVER: đăng ký người theo dõi.
    // [TIEU CHI 8 - Realtime] Server gắn AuctionNetworkBroadcaster vào đây để phát sự kiện tới client.
    public void addObserver(AuctionObserver observer) {
        if (observer == null) {
            throw new IllegalArgumentException(
                    "Observer không được null");
        }

        bidLock.lock();

        try {
            if (!observers.contains(observer)) {
                observers.add(observer);
            }
        } finally {
            bidLock.unlock();
        }
    }

    // removeObserver() - hủy đăng ký; observer không còn nhận sự kiện của phiên này.
    public void removeObserver(AuctionObserver observer) {
        bidLock.lock();

        try {
            observers.remove(observer);
        } finally {
            bidLock.unlock();
        }
    }

    /*
     * notifyObservers() - gửi một sự kiện tới mọi observer trong danh sách.
     * Nhận vào: listeners (bản sao đã chụp trong khóa) và notification (việc cần
     *           làm với mỗi observer, viết bằng lambda).
     * notification là hành động cần thực hiện với từng observer.
     * Một observer lỗi không ngăn thông báo cho các observer còn lại.
     */
    // [TIEU CHI 3 - Design Pattern] OBSERVER: báo cho từng observer.
    // [TIEU CHI 8 - Realtime] Điểm xuất phát của cập nhật realtime.
    // [TIEU CHI 7 - Đồng thời] Gọi NGOÀI bidLock: observer chậm không chặn luồng khác.
    private void notifyObservers(
            List<AuctionObserver> listeners,
            Consumer<AuctionObserver> notification) {
        // Consumer là hành động nhận một Observer và không trả về giá trị.
        // Lambda truyền vào quyết định gửi bid mới, đổi trạng thái hay kết thúc.
        // accept(observer) thực hiện hành động đó với từng người nhận.

        for (AuctionObserver observer : listeners) {
            try {
                // Callback có thể đến xen kẽ giữa các luồng; giao diện đọc lại
                // trạng thái mới nhất thay vì ghi đè bằng dữ liệu của sự kiện cũ.
                notification.accept(observer);

            } catch (RuntimeException exception) {
                LOGGER.log(
                        Level.WARNING,
                        "Không thể gửi thông báo tới observer",
                        exception);
            }
        }
    }

    /*
     * Hai hàm đặc biệt mà Java Serialization tự gọi khi ghi/đọc đối tượng.
     * (private nhưng Java vẫn gọi được qua cơ chế serialization; không ai khác gọi.)
     * writeObject giữ bidLock để file không chứa trạng thái dở dang nếu có
     * người đặt giá đúng lúc đang lưu.
     * readObject tạo lại danh sách observer (trường transient đọc lên là null).
     */
    // [TIEU CHI 10 - MVC + DAO] Lưu phiên ra file (dùng bởi DataStore); giữ khóa để không ghi trạng thái dở dang.
    private void writeObject(ObjectOutputStream out) throws IOException {
        bidLock.lock();

        try {
            // Ghi mọi trường không transient theo cách mặc định.
            out.defaultWriteObject();
        } finally {
            bidLock.unlock();
        }
    }

    // readObject() - Java tự gọi khi DataStore.load() đọc phiên từ file: đọc trường rồi tạo lại danh sách observer rỗng (AuctionServer gắn lại broadcaster sau).
    private void readObject(ObjectInputStream in)
            throws IOException, ClassNotFoundException {
        // Đọc mọi trường theo cách mặc định, rồi tạo lại danh sách observer rỗng.
        in.defaultReadObject();
        observers = new ArrayList<>();
    }

    // ===================== GETTER / SETTER =====================
    // Các trường final (auctionId, item, seller, minimumIncrement, startTime)
    // không bao giờ đổi nên đọc không cần khóa.
    // Các trường có thể đổi (endTime, giá, trạng thái, người dẫn đầu, lịch sử)
    // phải đọc trong bidLock để luôn thấy giá trị mới nhất, không đọc lúc đang ghi dở.

    // Trả về: mã công khai của phiên.
    public String getAuctionId() {
        return auctionId;
    }

    // Trả về: sản phẩm đang được đấu giá.
    public Item getItem() {
        return item;
    }

    // Trả về: người bán tạo phiên.
    public Seller getSeller() {
        return seller;
    }

    // Trả về: bước giá tối thiểu.
    public BigDecimal getMinimumIncrement() {
        return minimumIncrement;
    }

    // Trả về: giờ mở phiên.
    public LocalDateTime getStartTime() {
        return startTime;
    }

    // Trả về: giờ kết thúc (có thể đã được anti-sniping gia hạn).
    // Có khóa vì Anti-sniping có thể đổi endTime trong lúc luồng khác đang đọc.
    // [TIEU CHI 15 - Anti-sniping] endTime đổi được do gia hạn nên đọc phải khóa.
    // [TIEU CHI 7 - Đồng thời] Đọc trong bidLock.
    public LocalDateTime getEndTime() {
        bidLock.lock();

        try {
            return endTime;
        } finally {
            bidLock.unlock();
        }
    }

    // Trả về: true nếu phiên đang bật chống đặt giá phút chót.
    public boolean isAntiSnipingEnabled() {
        bidLock.lock();

        try {
            return antiSnipingEnabled;
        } finally {
            bidLock.unlock();
        }
    }

    // Bật/tắt anti-sniping (người bán chọn khi tạo phiên).
    public void setAntiSnipingEnabled(boolean enabled) {
        bidLock.lock();

        try {
            antiSnipingEnabled = enabled;
        } finally {
            bidLock.unlock();
        }
    }

    // Trả về: giá cao nhất hiện tại.
    public BigDecimal getCurrentPrice() {
        bidLock.lock();

        try {
            return currentPrice;
        } finally {
            bidLock.unlock();
        }
    }

    // Trả về: trạng thái hiện tại của phiên.
    public AuctionStatus getStatus() {
        bidLock.lock();

        try {
            return status;
        } finally {
            bidLock.unlock();
        }
    }

    // Trả về: lượt đặt đang dẫn đầu, hoặc null nếu chưa ai đặt.
    public Bid getHighestBid() {
        bidLock.lock();

        try {
            return highestBid;
        } finally {
            bidLock.unlock();
        }
    }

    // Trả về: BẢN SAO chỉ-đọc của lịch sử đặt giá (List.copyOf), để bên ngoài
    // không sửa được danh sách gốc và không bị lỗi khi phiên thêm lượt mới.
    public List<Bid> getBidHistory() {
        bidLock.lock();

        try {
            return List.copyOf(bidHistory);
        } finally {
            bidLock.unlock();
        }
    }
}
