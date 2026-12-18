package model.item;

import java.math.BigDecimal;
import model.Entity;

// [TIEU CHI 1 - Thiết kế lớp & cây kế thừa] Item kế thừa Entity; là lớp cha của Art, Electronics, Vehicle.
// [TIEU CHI 2 - OOP] Abstraction: lớp trừu tượng.
public abstract class Item extends Entity {
    // ID và thời gian tạo/cập nhật được kế thừa từ Entity.
    private String name;
    private BigDecimal startingPrice;
    private ItemStatus status;
    private String description;
    private String imageLink;
    // Mã (id) của người bán sở hữu sản phẩm. Lưu mã thay vì lưu cả đối tượng Seller
    // để Item không phụ thuộc vào gói user, và để so sánh quyền theo mã người dùng
    // (cùng cách với closeAndSettle()/cancelAuction() trong Auction).
    // null nghĩa là sản phẩm chưa được gán chủ.
    private String ownerId;

    // Không truyền ID: Entity tự tạo ID.
    public Item(String name, BigDecimal startingPrice) {
        this(null, name, startingPrice);
    }

    // Có truyền ID: Entity tiếp nhận và xử lý ID.
    public Item(String id, String name, BigDecimal startingPrice) {
        super(id);

        // Hai hàm kiểm tra được tách riêng để updateDetails() dùng lại đúng
        // cùng một luật, không phải chép lại điều kiện ở hai nơi.
        validateName(name);
        validateStartingPrice(startingPrice);

        this.name = name.trim();
        this.startingPrice = startingPrice;
        this.status = ItemStatus.AVAILABLE;
    }

    // static: hàm chỉ kiểm tra tham số, không đọc dữ liệu của đối tượng nào.
    private static void validateName(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Tên sản phẩm không được để trống");
        }
    }

    // validateStartingPrice() - giá khởi điểm phải > 0, sai thì ném IllegalArgumentException. Ai gọi: constructor và hàm sửa sản phẩm.
    private static void validateStartingPrice(BigDecimal startingPrice) {
        if (startingPrice == null
                || startingPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "Giá khởi điểm phải lớn hơn 0");
        }
    }

    /*
     * Sửa thông tin sản phẩm (chức năng "sửa" của màn hình Seller).
     * Kiểm tra TẤT CẢ dữ liệu trước rồi mới gán: nếu tên đúng mà giá sai thì
     * không trường nào bị đổi, tránh sản phẩm bị sửa dở dang.
     * Hàm này không kiểm tra quyền; AuctionManager.updateItem() kiểm tra người
     * gọi có phải chủ sở hữu và sản phẩm có đang nằm trong phiên nào không.
     */
    public void updateDetails(
            String name,
            BigDecimal startingPrice,
            String description) {
        validateName(name);
        validateStartingPrice(startingPrice);

        this.name = name.trim();
        this.startingPrice = startingPrice;
        this.description = description;
        markUpdated();
    }

    // getOwnerId() - trả về mã người bán sở hữu.
    public String getOwnerId() {
        return ownerId;
    }

    /*
     * Gán chủ sở hữu. Chỉ gán được một lần: sản phẩm đã có chủ thì không ai
     * đổi được sang người khác (gán lại đúng mã cũ thì không sao).
     */
    public void setOwnerId(String ownerId) {
        if (ownerId == null || ownerId.isBlank()) {
            throw new IllegalArgumentException(
                    "Mã chủ sở hữu không được để trống");
        }

        if (this.ownerId != null && !this.ownerId.equals(ownerId)) {
            throw new IllegalStateException(
                    "Sản phẩm đã có chủ sở hữu");
        }

        this.ownerId = ownerId;
        markUpdated();
    }

    // true khi userId đúng là mã của chủ sở hữu.
    // Viết ownerId.equals(userId) sau khi kiểm tra ownerId != null để không bị
    // NullPointerException với sản phẩm chưa có chủ.
    public boolean isOwnedBy(String userId) {
        return ownerId != null && ownerId.equals(userId);
    }

    // Các lớp con tự xác định loại sản phẩm.
    // [TIEU CHI 2 - OOP] Abstraction + Polymorphism: hàm trừu tượng, mỗi lớp con BẮT BUỘC override (xem Art/Electronics/Vehicle).
    public abstract String getCategory();

    // isValid() - hỏi: dữ liệu hợp lệ (tên không rỗng, giá > 0, có trạng thái).
    public boolean isValid() {
        return name != null
                && !name.trim().isEmpty()
                && startingPrice != null
                && startingPrice.compareTo(BigDecimal.ZERO) > 0
                && status != null;
    }

    // getName() - trả về tên.
    public String getName() {
        return name;
    }

    // getStartingPrice() - trả về giá khởi điểm.
    public BigDecimal getStartingPrice() {
        return startingPrice;
    }

    // getStatus() - trả về trạng thái.
    public ItemStatus getStatus() {
        return status;
    }

    // getDescription() - trả về mô tả.
    public String getDescription() {
        return description;
    }

    // getImageLink() - trả về đường dẫn ảnh.
    public String getImageLink() {
        return imageLink;
    }

    // setImageLink() - gán đường dẫn ảnh.
    // setImageLink() - gán đường dẫn ảnh và cập nhật thời điểm sửa (markUpdated).
    public void setImageLink(String imageLink) {
        this.imageLink = imageLink;
        markUpdated();
    }

    // setStatus() - gán trạng thái.
    // setStatus() - đổi trạng thái sản phẩm (không cho null). Ai gọi: Auction (IN_AUCTION khi tạo phiên, SOLD/UNSOLD khi kết thúc, CANCELED khi hủy).
    public void setStatus(ItemStatus status) {
        if (status == null) {
            throw new IllegalArgumentException(
                    "Trạng thái sản phẩm không được null");
        }

        this.status = status;
        markUpdated();
    }

    // setDescription() - gán mô tả.
    // setDescription() - gán mô tả. Ai gọi: ClientHandler (tạo phiên / sửa sản phẩm), ServerLauncher (dữ liệu mẫu).
    public void setDescription(String description) {
        this.description = description;
        markUpdated();
    }
}