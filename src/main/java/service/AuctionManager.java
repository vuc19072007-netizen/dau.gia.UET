package service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import model.auction.Auction;
import model.auction.AuctionStatus;
import factory.ItemFactory;
import model.item.Item;
import model.item.ItemStatus;
import model.item.ItemType;
import model.user.Admin;
import model.user.Bidder;
import model.user.Seller;
import model.user.User;
import persistence.DataStore;

/*
 * AuctionManager - "bộ não" của server (mẫu SINGLETON).
 * Giữ TẤT CẢ dữ liệu khi server chạy: danh sách người dùng, sản phẩm, phiên đấu giá,
 * và một đồng hồ nền tự mở/đóng phiên đúng giờ.
 * ClientHandler (tầng mạng) nhận yêu cầu từ client rồi gọi các hàm ở đây.
 * <p>
 * Đa luồng: nhiều ClientHandler (mỗi client một luồng) cùng gọi vào manager,
 * nên các hàm đọc/ghi danh sách đều synchronized (khóa trên chính đối tượng manager).
 * Riêng việc đặt giá thì khóa ở từng phiên (bidLock trong Auction), không khóa manager,
 * để đặt giá ở hai phiên khác nhau chạy song song được.
 * <p>
 * final: không lớp nào kế thừa được, tránh tạo lớp con phá vỡ Singleton.
 */
// [TIEU CHI 3 - Design Pattern] SINGLETON: cả server chỉ có một AuctionManager (xem instance, constructor private, getInstance).
// [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Nơi quản lý người dùng và sản phẩm (register, login, addItem, updateItem, removeItem...).
public final class AuctionManager {

    // Một đối tượng dùng chung được tạo khi lớp khởi tạo.
    // (Eager initialization: JVM tạo sẵn lúc nạp lớp -> an toàn đa luồng, không cần synchronized.)
    // [TIEU CHI 3 - Design Pattern] SINGLETON (1/3): đối tượng duy nhất, tạo sẵn khi nạp lớp (eager).
    private static final AuctionManager instance =
            new AuctionManager();

    // Danh sách mọi phiên đấu giá.
    private final List<Auction> auctions = new ArrayList<>();
    // Danh sách mọi tài khoản (Bidder, Seller, Admin).
    private final List<User> users = new ArrayList<>();
    // Kho sản phẩm của tất cả người bán. Mỗi Item tự nhớ mã chủ sở hữu (ownerId).
    private final List<Item> items = new ArrayList<>();
    // Bộ lập lịch chạy một luồng nền, dùng chung cho mọi phiên.
    // Việc thay đổi từng phiên vẫn được bảo vệ bằng bidLock của chính phiên.
    private ScheduledExecutorService clock;

    // ===================== ĐỒNG HỒ NỀN (đa luồng) =====================

    /*
     * startClock() - bật đồng hồ tự động mở/đóng phiên.
     * Ai gọi : ServerLauncher lúc khởi động server.
     * Làm gì : tạo MỘT luồng nền tên "auction-clock", cứ 100 ms gọi updateAllAuctions().
     *          Đồng hồ đang chạy rồi thì không tạo thêm (gọi 2 lần vẫn an toàn).
     * Trả về : không.
     * synchronized khóa manager, ngăn hai nơi cùng tạo hai đồng hồ.
     */
    // [TIEU CHI 7 - Đồng thời] Luồng nền 'auction-clock' chạy mỗi 100 ms (ScheduledExecutorService).
    // [TIEU CHI 5 - Chức năng đấu giá] Phiên tự mở/đóng đúng giờ nhờ đồng hồ này.
    public synchronized void startClock() {
        if (clock != null && !clock.isShutdown()) {
            return;
        }
        // Lambda "task -> {...}" là ThreadFactory: quy định luồng được tạo ra như thế nào.
        clock = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "auction-clock");
            // Daemon không giữ JVM sống nếu ứng dụng đã đóng mọi luồng chính.
            thread.setDaemon(true);
            return thread;
        });
        // this::updateAllAuctions tương đương () -> updateAllAuctions().
        // Chạy ngay lần đầu; mỗi lần xong nghỉ 100 ms rồi chạy tiếp.
        // Độ trễ cập nhật trạng thái có thể lớn hơn 100 ms nếu hệ thống đang bận.
        clock.scheduleWithFixedDelay(this::updateAllAuctions, 0, 100, TimeUnit.MILLISECONDS);
    }

    /*
     * updateAllAuctions() - một "nhịp" của đồng hồ.
     * Làm gì : gọi updateTime() của từng phiên để phiên tự đổi trạng thái theo giờ.
     * Trả về : không.
     * Lỗi ở một phiên chỉ được ghi log, không làm dừng đồng hồ.
     */
    public void updateAllAuctions() {
        // Chụp danh sách rồi bỏ khóa manager trước khi gọi Auction/Observer.
        // (getAllAuction() là synchronized và trả bản sao; vòng for chạy trên bản sao,
        //  nên client khác vẫn thêm phiên mới được trong lúc đồng hồ đang duyệt.)
        for (Auction auction : getAllAuction()) {
            try { auction.updateTime(); }
            catch (RuntimeException error) {
                // Một phiên lỗi không được làm dừng lịch cập nhật các phiên còn lại.
                Logger.getLogger(AuctionManager.class.getName())
                        .log(Level.WARNING, "Không cập nhật được phiên", error);
            }
        }
    }

    /*
     * stopClock() - tắt đồng hồ nền.
     * Ai gọi : shutdown hook của ServerLauncher khi tắt server, và reset() trong test.
     * Làm gì : shutdownNow() dừng luồng "auction-clock"; gán null để startClock() tạo lại được.
     * Gọi khi đóng JavaFX để dừng tác vụ nền. Có thể gọi nhiều lần an toàn.
     */
    public synchronized void stopClock() {
        if (clock != null) {
            clock.shutdownNow();
            clock = null;
        }
    }

    /*
     * reset() - đưa manager về trạng thái trống.
     * Làm gì : dừng đồng hồ, xóa hết người dùng, sản phẩm và phiên.
     * Vì AuctionManager là Singleton (cả chương trình dùng chung một
     * đối tượng), dữ liệu của test trước sẽ còn nguyên ở test sau nếu không xóa.
     * Các test gọi hàm này trong @BeforeEach/@AfterEach để mỗi test bắt đầu sạch.
     * Chỉ dùng cho test và khi tải lại dữ liệu; không gọi lúc server đang phục vụ.
     */
    public synchronized void reset() {
        stopClock();
        auctions.clear();
        users.clear();
        items.clear();
    }

    // ===================== LƯU / TẢI DỮ LIỆU (dùng DataStore của Người 5) =====================

    /*
     * saveTo() - ghi toàn bộ người dùng, phiên đấu giá và kho sản phẩm ra file.
     * Nhận vào: store - đối tượng DataStore biết đường dẫn file.
     * Trả về : không. store null thì ném IllegalArgumentException.
     * synchronized: trong lúc chụp các danh sách, không ai thêm/xóa được.
     * Truyền bản sao (List.copyOf) để DataStore không giữ danh sách gốc.
     * Nên gọi lúc tắt server hoặc lúc hệ thống đang rảnh: ví của từng Bidder và
     * từng phiên được khóa riêng, nên nếu có lượt đặt giá chạy đúng lúc đang ghi
     * thì ví và phiên trong file có thể lệch nhau một lượt.
     * Lưu cả kho sản phẩm, để sản phẩm chưa lên phiên nào không bị mất.
     * Ba danh sách nằm trong MỘT lần ghi nên một sản phẩm vừa ở kho vừa ở phiên
     * vẫn là cùng một đối tượng sau khi tải lại.
     */
    // [TIEU CHI 10 - MVC + DAO] DAO: lưu toàn bộ dữ liệu qua DataStore.
    public synchronized void saveTo(DataStore store) {
        if (store == null) {
            throw new IllegalArgumentException(
                    "Thiếu nơi lưu dữ liệu");
        }

        store.save(List.copyOf(users), List.copyOf(auctions), List.copyOf(items));
    }

    /*
     * loadFrom() - thay toàn bộ dữ liệu đang có bằng dữ liệu trong file.
     * Nhận vào: store - nơi đọc dữ liệu.
     * Trả về : true nếu đã tải xong; false nếu file chưa tồn tại (lần chạy đầu tiên),
     *          khi đó dữ liệu hiện tại được giữ nguyên (ServerLauncher sẽ nạp dữ liệu mẫu).
     * Kho sản phẩm lấy từ file; file của bản cũ không có kho thì dựng lại từ các phiên.
     * Sau khi tải, danh sách observer của mọi phiên đều rỗng (xem Auction):
     * Server 2 và giao diện phải đăng ký lại bằng addObserver().
     * Gọi hàm này TRƯỚC khi mở server để chưa có client nào giữ đối tượng cũ.
     */
    public synchronized boolean loadFrom(DataStore store) {
        if (store == null) {
            throw new IllegalArgumentException(
                    "Thiếu nơi lưu dữ liệu");
        }

        DataStore.SystemState state = store.load();

        if (state == null) {
            return false;
        }

        // Xóa dữ liệu cũ trong bộ nhớ rồi thay bằng dữ liệu từ file.
        auctions.clear();
        users.clear();
        items.clear();

        users.addAll(state.getUsers());
        auctions.addAll(state.getAuctions());
        items.addAll(state.getItems());

        for (Auction auction : auctions) {
            Item item = auction.getItem();

            // Một sản phẩm có thể xuất hiện ở nhiều phiên (đăng lại sau khi hủy);
            // chỉ đưa vào kho một lần.
            if (findItem(item.getId()) == null) {
                items.add(item);
            }
        }

        return true;
    }

    // ===================== SINGLETON =====================

    // Constructor private: ngăn các lớp khác gọi new AuctionManager().
    // [TIEU CHI 3 - Design Pattern] SINGLETON (2/3): constructor private, bên ngoài không new được.
    private AuctionManager() {
    }

    /*
     * getInstance() - cách DUY NHẤT để lấy manager.
     * Trả về: đối tượng AuctionManager dùng chung của cả chương trình.
     * Singleton chỉ đảm bảo có một manager; an toàn đa luồng của dữ liệu
     * được cung cấp riêng bởi synchronized/ReentrantLock, không tự có từ Singleton.
     */
    // [TIEU CHI 3 - Design Pattern] SINGLETON (3/3): cách duy nhất để lấy manager.
    public static AuctionManager getInstance() {
        return instance;
    }

    // ===================== PHIÊN ĐẤU GIÁ =====================

    /*
     * createAuction() - người bán tạo phiên mới cho một sản phẩm.
     * Nhận vào: sản phẩm, người bán, bước giá, giờ bắt đầu, giờ kết thúc.
     * Làm gì : 1. kiểm tra người bán có phải chủ sản phẩm không;
     *          2. tạo Auction (constructor tự kiểm tra tham số);
     *          3. đăng ký phiên vào danh sách (addAuction kiểm tra trùng/sản phẩm bận);
     *          4. ghi nhận chủ sở hữu và đưa sản phẩm vào kho nếu chưa có.
     * Trả về : phiên vừa tạo (trạng thái OPEN; đồng hồ sẽ tự mở khi tới giờ).
     * Ném lỗi: IllegalArgumentException nếu không phải chủ, tham số sai,
     *          hoặc sản phẩm đang ở phiên khác chưa xong.
     * Tạo đối tượng phiên và đăng ký vào manager.
     */
    // [TIEU CHI 5 - Chức năng đấu giá] Người bán tạo phiên đấu giá.
    public Auction createAuction(
            Item item,
            Seller seller,
            BigDecimal minimumIncrement,
            LocalDateTime startTime,
            LocalDateTime endTime) {

        // Kiểm tra quyền TRƯỚC khi tạo phiên: người bán chỉ được đưa sản phẩm
        // của chính mình lên đấu giá.
        checkCanAuction(item, seller);

        Auction auction = new Auction(
                item,
                seller,
                minimumIncrement,
                startTime,
                endTime);

        addAuction(auction);
        // Chỉ ghi nhận chủ sở hữu sau khi phiên đã tạo và đăng ký thành công.
        adoptItem(item, seller);
        return auction;
    }

    /*
     * checkCanAuction() - kiểm tra quyền đưa sản phẩm lên đấu giá.
     * Sản phẩm đã có chủ thì chỉ đúng chủ đó được tạo phiên.
     * Sản phẩm CHƯA có chủ (tạo bằng new Electronics(...) theo kiểu cũ, không qua
     * addItem()) thì vẫn cho qua để code cũ tiếp tục chạy; adoptItem() sẽ gán chủ.
     * item/seller null được bỏ qua ở đây vì constructor của Auction đã báo lỗi đó.
     * Trả về: không. Không phải chủ thì ném IllegalArgumentException.
     */
    private void checkCanAuction(Item item, Seller seller) {
        if (item == null || seller == null) {
            return;
        }

        if (item.getOwnerId() != null && !item.isOwnedBy(seller.getId())) {
            throw new IllegalArgumentException(
                    "Chỉ chủ sở hữu được tạo phiên cho sản phẩm này");
        }
    }

    /*
     * adoptItem() - "nhận nuôi" sản phẩm kiểu cũ.
     * Đưa sản phẩm kiểu cũ vào kho và gán chủ, để getItemsOf() của người bán
     * nhìn thấy nó. Sản phẩm đã ở trong kho thì không thêm lần nữa.
     * Trả về: không.
     */
    private synchronized void adoptItem(Item item, Seller seller) {
        if (item.getOwnerId() == null) {
            item.setOwnerId(seller.getId());
        }

        if (findItem(item.getId()) == null) {
            items.add(item);
        }
    }

    /*
     * addAuction() - thêm một phiên đã tạo sẵn vào danh sách.
     * Làm gì : từ chối phiên null, phiên trùng mã, hoặc sản phẩm đang bận ở phiên khác.
     * Trả về : không. Sai thì ném IllegalArgumentException.
     * synchronized: hai người cùng đăng một sản phẩm cùng lúc thì chỉ một người được.
     */
    public synchronized void addAuction(Auction auction) {
        if (auction == null) {
            throw new IllegalArgumentException(
                    "Phiên đấu giá không được null");
        }

        if (getAuction(auction.getAuctionId()) != null) {
            throw new IllegalArgumentException(
                    "Mã phiên đấu giá đã tồn tại");
        }

        /*
         * Kiểm tra sản phẩm đã xuất hiện trong phiên khác chưa.
         * Theo quy tắc hiện tại, chỉ đăng lại khi:
         * - Phiên cũ đã hủy; hoặc
         * - Phiên cũ kết thúc mà không có người đặt giá.
         */
        if (hasUnresolvedAuction(auction.getItem().getId())) {
            throw new IllegalArgumentException(
                    "Sản phẩm đang có phiên chưa giải quyết "
                    + "hoặc đã bán");
        }

        auctions.add(auction);
    }

    /*
     * hasUnresolvedAuction() - sản phẩm có đang "bận" không?
     * Trả về: true nếu sản phẩm còn dính tới một phiên chưa giải quyết xong hoặc đã bán.
     * Một phiên cũ được coi là "đã giải quyết, sản phẩm rảnh" khi:
     * - Phiên đã hủy (CANCELED); hoặc
     * - Phiên kết thúc (FINISHED) mà không ai đặt giá.
     * Các trường hợp còn lại (OPEN, RUNNING, FINISHED có người thắng, PAID)
     * đều coi là sản phẩm đang bận.
     * Tách thành hàm riêng vì ba nơi cùng cần luật này: đăng phiên mới,
     * sửa sản phẩm và xóa sản phẩm.
     */
    private boolean hasUnresolvedAuction(String itemId) {
        for (Auction existing : auctions) {
            // Bỏ qua phiên của sản phẩm khác.
            if (!existing.getItem().getId().equals(itemId)) {
                continue;
            }

            AuctionStatus existingStatus = existing.getStatus();

            boolean resolved =
                    existingStatus == AuctionStatus.CANCELED
                    || (existingStatus == AuctionStatus.FINISHED
                        && existing.getHighestBid() == null);

            if (!resolved) {
                return true;
            }
        }

        return false;
    }

    // ===================== QUẢN LÝ SẢN PHẨM (màn hình Seller) =====================

    /*
     * addItem() - thêm sản phẩm mới cho một người bán.
     * Nhận vào: người bán, loại (ART/ELECTRONICS/VEHICLE), tên, giá khởi điểm.
     * - Người bán phải là tài khoản đã đăng ký trong hệ thống và chưa bị khóa.
     * - ItemFactory.getFactory(type) chọn đúng nhà máy (Art/Electronics/Vehicle);
     *   createItem() tạo đúng lớp con. Manager không cần biết lớp con cụ thể:
     *   đây là chỗ dùng mẫu Factory Method.
     * - Tên rỗng, giá <= 0 hay type null bị các lớp Item/ItemFactory từ chối
     *   bằng IllegalArgumentException.
     * Trả về sản phẩm vừa tạo để server gửi lại cho giao diện.
     */
    // [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Người bán thêm sản phẩm.
    public synchronized Item addItem(
            Seller seller,
            ItemType type,
            String name,
            BigDecimal startingPrice) {

        if (seller == null || getUser(seller.getId()) == null) {
            throw new IllegalArgumentException(
                    "Người bán chưa đăng ký trong hệ thống");
        }

        if (!seller.isActive()) {
            throw new IllegalStateException(
                    "Tài khoản đang bị khóa");
        }

        // FACTORY METHOD: chọn nhà máy theo loại, nhà máy tạo đúng lớp con.
        // [TIEU CHI 3 - Design Pattern] FACTORY METHOD - CHỖ DÙNG: manager không biết lớp con cụ thể, nhà máy tự tạo.
        Item item = ItemFactory.getFactory(type)
                .createItem(name, startingPrice);

        item.setOwnerId(seller.getId());
        items.add(item);
        return item;
    }

    /*
     * getItem() - tìm sản phẩm theo mã.
     * Trả về: sản phẩm, hoặc null nếu không có (giống getAuction/getUser).
     * Ném lỗi: IllegalArgumentException nếu mã rỗng.
     */
    public synchronized Item getItem(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            throw new IllegalArgumentException(
                    "Mã sản phẩm không được để trống");
        }

        return findItem(itemId);
    }

    /*
     * findItem() - vòng lặp tìm sản phẩm theo mã; không có thì trả null.
     * Vòng lặp tìm kiếm dùng chung cho các hàm đã giữ khóa manager.
     * (Không synchronized vì chỉ được gọi từ bên trong hàm đã synchronized.)
     */
    private Item findItem(String itemId) {
        for (Item item : items) {
            if (item.getId().equals(itemId)) {
                return item;
            }
        }

        return null;
    }

    /*
     * getItemsOf() - danh sách sản phẩm của một người bán, để màn hình Seller hiển thị.
     * Trả về: danh sách mới chỉ gồm sản phẩm có ownerId = sellerId (không sửa được).
     */
    public synchronized List<Item> getItemsOf(String sellerId) {
        List<Item> result = new ArrayList<>();

        for (Item item : items) {
            if (item.isOwnedBy(sellerId)) {
                result.add(item);
            }
        }

        // Trả bản sao không sửa được, giống getAllAuction().
        return List.copyOf(result);
    }

    /*
     * updateItem() - sửa tên, giá khởi điểm và mô tả của sản phẩm.
     * actor là người đang đăng nhập gửi yêu cầu (Server 2 lấy từ kết nối).
     * Làm gì : requireEditableItem() kiểm tra quyền + sản phẩm không bận, rồi mới sửa.
     * Trả về : không. Không đủ điều kiện thì ném lỗi và sản phẩm giữ nguyên.
     */
    // [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Sửa sản phẩm (chỉ chủ sở hữu, sản phẩm không đang đấu giá).
    public synchronized void updateItem(
            User actor,
            String itemId,
            String name,
            BigDecimal startingPrice,
            String description) {

        Item item = requireEditableItem(actor, itemId);
        item.updateDetails(name, startingPrice, description);
    }

    /*
     * removeItem() - xóa sản phẩm khỏi kho.
     * Điều kiện giống hệt sửa sản phẩm (đúng chủ, sản phẩm không bận).
     * Trả về: không.
     */
    // [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Xóa sản phẩm (điều kiện như sửa).
    public synchronized void removeItem(User actor, String itemId) {
        Item item = requireEditableItem(actor, itemId);
        items.remove(item);
    }

    /*
     * requireEditableItem() - các kiểm tra chung trước khi sửa hoặc xóa.
     * Trả về: sản phẩm nếu qua hết kiểm tra; không qua thì ném lỗi.
     * 1. Có người yêu cầu và tài khoản chưa bị khóa.
     * 2. Sản phẩm tồn tại.
     * 3. Người yêu cầu đúng là chủ sở hữu ("Seller chỉ sửa sản phẩm của mình").
     * 4. Sản phẩm không dính tới phiên nào chưa xong và chưa bán. Lý do: Auction
     *    chép giá khởi điểm lúc tạo phiên; nếu cho sửa giá khi phiên đang mở thì
     *    giá trong sản phẩm và giá trong phiên sẽ lệch nhau.
     * Kiểm tra cả hasUnresolvedAuction() lẫn trạng thái, vì phiên còn OPEN (chưa
     * tới giờ) thì trạng thái sản phẩm vẫn là AVAILABLE.
     */
    private Item requireEditableItem(User actor, String itemId) {
        if (actor == null) {
            throw new IllegalArgumentException(
                    "Thiếu thông tin người yêu cầu");
        }

        if (!actor.isActive()) {
            throw new IllegalStateException(
                    "Tài khoản đang bị khóa");
        }

        Item item = getItem(itemId);

        if (item == null) {
            throw new IllegalArgumentException(
                    "Không tìm thấy sản phẩm");
        }

        if (!item.isOwnedBy(actor.getId())) {
            throw new IllegalArgumentException(
                    "Chỉ chủ sở hữu được sửa hoặc xóa sản phẩm");
        }

        boolean busy = hasUnresolvedAuction(item.getId())
                || item.getStatus() == ItemStatus.IN_AUCTION
                || item.getStatus() == ItemStatus.SOLD;

        if (busy) {
            throw new IllegalStateException(
                    "Sản phẩm đang trong phiên đấu giá hoặc đã bán");
        }

        return item;
    }

    // ===================== TÀI KHOẢN (đăng ký, màn hình Admin) =====================

    /*
     * register() - đăng ký tài khoản từ dữ liệu thô của form đăng ký.
     * Nhận vào: vai trò, tên, số điện thoại, mật khẩu, địa chỉ.
     * - role chỉ nhận "BIDDER" hoặc "SELLER". Không cho tự đăng ký "ADMIN":
     *   nếu cho thì ai cũng tự cấp quyền quản trị cho mình được.
     * - Kiểm tra tên, số điện thoại 10 số, mật khẩu 8-15 ký tự nằm sẵn trong
     *   constructor của User, nên ở đây không viết lại.
     * - addUser() kiểm tra trùng số điện thoại. Hàm này synchronized nên hai
     *   người đăng ký cùng một số cùng lúc thì chỉ một người thành công.
     * Trả về tài khoản vừa tạo.
     */
    // [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Đăng ký tài khoản; chặn tự đăng ký ADMIN.
    public synchronized User register(
            String role,
            String name,
            String phoneNumber,
            String password,
            String address) {

        if (role == null) {
            throw new IllegalArgumentException(
                    "Vui lòng chọn vai trò");
        }

        User user;

        // switch trên String: so nội dung chuỗi (giống equals), phân biệt hoa thường.
        switch (role) {
            case "BIDDER":
                user = new Bidder(name, phoneNumber, password, address);
                break;
            case "SELLER":
                user = new Seller(name, phoneNumber, password, address);
                break;
            default:
                throw new IllegalArgumentException(
                        "Chỉ đăng ký được vai trò BIDDER hoặc SELLER");
        }

        addUser(user);
        return user;
    }

    /*
     * getAllUsers() - danh sách mọi tài khoản cho màn hình Admin (xem, khóa, mở khóa).
     * Chỉ Admin đang hoạt động được xem, vì danh sách chứa thông tin của mọi người.
     * Trả bản sao không thêm/xóa được; việc khóa/mở khóa vẫn đi qua
     * Admin.banUser()/unBanUser() trên từng tài khoản.
     * Ném lỗi: IllegalArgumentException nếu actor không phải Admin đang hoạt động.
     */
    // [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Admin xem danh sách tài khoản.
    public synchronized List<User> getAllUsers(User actor) {
        // instanceof: kiểm tra kiểu THẬT của đối tượng lúc chạy (đa hình).
        if (!(actor instanceof Admin) || !actor.isActive()) {
            throw new IllegalArgumentException(
                    "Chỉ admin được xem danh sách tài khoản");
        }

        return List.copyOf(users);
    }

    /*
     * getAuction() - tìm phiên theo mã.
     * Trả về: phiên, hoặc null nếu không có. Mã rỗng thì ném IllegalArgumentException.
     */
    public synchronized Auction getAuction(String auctionId) {
        if (auctionId == null || auctionId.isBlank()) {
            throw new IllegalArgumentException(
                    "Mã phiên không được để trống");
        }

        for (Auction auction : auctions) {
            if (auctionId.equals(auction.getAuctionId())) {
                return auction;
            }
        }

        return null;
    }

    /*
     * getAllAuction() - lấy mọi phiên (màn hình danh sách phiên, đồng hồ nền).
     * Trả về: bản sao chỉ-đọc, an toàn để duyệt ngoài khóa.
     */
    public synchronized List<Auction> getAllAuction() {
        // Trả bản sao không cho thêm/xóa phần tử.
        return List.copyOf(auctions);
    }

    /*
     * addUser() - thêm một tài khoản đã tạo sẵn vào hệ thống.
     * Làm gì : từ chối null, trùng mã, hoặc trùng số điện thoại (số điện thoại là
     *          tên đăng nhập nên phải duy nhất).
     * Trả về : không. Sai thì ném IllegalArgumentException.
     */
    public synchronized void addUser(User user) {
        if (user == null) {
            throw new IllegalArgumentException(
                    "Người dùng không được null");
        }

        if (getUser(user.getId()) != null) {
            throw new IllegalArgumentException(
                    "Mã người dùng đã tồn tại");
        }

        for (User existing : users) {
            if (existing.getPhoneNumber()
                    .equals(user.getPhoneNumber())) {
                throw new IllegalArgumentException(
                        "Số điện thoại đã được sử dụng");
            }
        }

        users.add(user);
    }

    /*
     * getUser() - tìm tài khoản theo mã.
     * Trả về: tài khoản, hoặc null nếu không có. Mã rỗng thì ném IllegalArgumentException.
     */
    public synchronized User getUser(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException(
                    "Mã người dùng không được để trống");
        }

        for (User user : users) {
            if (userId.equals(user.getId())) {
                return user;
            }
        }

        return null;
    }

    /*
     * login() - đăng nhập bằng số điện thoại + mật khẩu.
     * Trả về : đúng đối tượng User mà manager đang quản lý (không phải bản sao),
     *          để mọi thao tác sau đó (đặt giá, giữ tiền) tác động lên ví thật.
     * Ném lỗi: IllegalArgumentException nếu thiếu dữ liệu hoặc sai số điện thoại/mật khẩu;
     *          IllegalStateException nếu tài khoản bị admin khóa.
     * Thông báo sai chung "số điện thoại hoặc mật khẩu" để không lộ số nào đã đăng ký.
     */
    // [TIEU CHI 4 - Quản lý người dùng, sản phẩm] Đăng nhập bằng số điện thoại + mật khẩu; tài khoản bị khóa không vào được.
    public synchronized User login(
            String phoneNumber,
            String password) {

        if (phoneNumber == null || password == null) {
            throw new IllegalArgumentException(
                    "Vui lòng nhập số điện thoại và mật khẩu");
        }

        // Bỏ khoảng trắng thừa người dùng lỡ gõ ở hai đầu số điện thoại.
        String phone = phoneNumber.trim();

        for (User user : users) {
            boolean correctPhone =
                    user.getPhoneNumber().equals(phone);

            boolean correctPassword =
                    user.getPassword().equals(password);

            if (correctPhone && correctPassword) {
                if (!user.isActive()) {
                    throw new IllegalStateException(
                            "Tài khoản đang bị khóa");
                }

                // Trả đúng đối tượng đang được manager quản lý.
                return user;
            }
        }

        throw new IllegalArgumentException(
                "Số điện thoại hoặc mật khẩu không đúng");
    }
}
