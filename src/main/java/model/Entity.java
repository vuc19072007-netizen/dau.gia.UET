package model;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.UUID;

/*
 * Entity - LỚP TRỪU TƯỢNG gốc của mọi thực thể (User, Item, Bid).
 * Gom phần chung: mã định danh (id), thời điểm tạo, thời điểm sửa gần nhất.
 * abstract: không tạo được "new Entity()", chỉ tạo các lớp con cụ thể.
 * implements Serializable: mọi lớp con tự động ghi ra file được (DataStore).
 */
// [TIEU CHI 1 - Thiết kế lớp & cây kế thừa] Gốc cây kế thừa: Entity -> User -> Bidder/Seller/Admin; Entity -> Item -> Art/Electronics/Vehicle; Entity -> Bid.
// [TIEU CHI 2 - OOP] Abstraction: lớp trừu tượng, không new Entity() được, chỉ tạo lớp con.
public abstract class Entity implements Serializable {
    private static final long serialVersionUID = 1L;

    // final: gán một lần trong constructor, không bao giờ đổi (đóng gói + an toàn đa luồng).
    // [TIEU CHI 2 - OOP] Encapsulation: trường private final, bên ngoài chỉ đọc qua getId().
    private final String id;
    private final LocalDateTime createdAt;
    // Có thể đổi mỗi khi đối tượng bị sửa -> đọc/ghi qua hàm synchronized.
    private LocalDateTime updatedAt;

    // Constructor không có id: tự sinh id ngẫu nhiên (gọi sang constructor bên dưới với null).
    protected Entity() {
        this(null);
    }

    /*
     * Constructor có id - dùng khi đã có sẵn mã (ví dụ tạo lại từ dữ liệu cũ).
     * id rỗng/null thì sinh UUID ngẫu nhiên; ngược lại cắt khoảng trắng rồi dùng.
     * protected: chỉ lớp con gọi được qua super(...).
     */
    protected Entity(String id) {
        this.id = (id == null || id.isBlank())
                ? UUID.randomUUID().toString()
                : id.trim();

        this.createdAt = LocalDateTime.now();
        this.updatedAt = this.createdAt;
    }

    // Trả về: mã định danh duy nhất. Dùng để so "cùng một người/vật" (equals trên id).
    public String getId() {
        return id;
    }

    // Trả về: thời điểm tạo đối tượng.
    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    // Trả về: thời điểm sửa gần nhất. synchronized vì luồng khác có thể đang markUpdated().
    public synchronized LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    // Lớp con gọi sau mỗi lần sửa dữ liệu (nạp tiền, đổi mật khẩu...) để cập nhật updatedAt.
    protected synchronized void markUpdated() {
        updatedAt = LocalDateTime.now();
    }
}
