package common.network.payload;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Yêu cầu thêm hoặc sửa sản phẩm. Thêm mới thì itemId = null.
 * category chỉ dùng khi thêm mới: "ART", "ELECTRONICS", "VEHICLE".
 */
public class ItemRequestPayload implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String itemId;
    private final String category;
    private final String name;
    private final String description;
    private final BigDecimal startingPrice;

    // Constructor. Ai gọi: SellerDashboardController.saveItem() (nút Thêm/Lưu). itemId = null nghĩa là thêm mới.
    public ItemRequestPayload(
            String itemId,
            String category,
            String name,
            String description,
            BigDecimal startingPrice) {
        this.itemId = itemId;
        this.category = category;
        this.name = name;
        this.description = description;
        this.startingPrice = startingPrice;
    }

    // getItemId() - trả về mã sản phẩm.
    public String getItemId() {
        return itemId;
    }

    // getCategory() - trả về loại sản phẩm (ART/ELECTRONICS/VEHICLE).
    public String getCategory() {
        return category;
    }

    // getName() - trả về tên.
    public String getName() {
        return name;
    }

    // getDescription() - trả về mô tả.
    public String getDescription() {
        return description;
    }

    // getStartingPrice() - trả về giá khởi điểm.
    public BigDecimal getStartingPrice() {
        return startingPrice;
    }
}
