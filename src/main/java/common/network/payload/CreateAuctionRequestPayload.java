package common.network.payload;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Payload cho CREATE_AUCTION_REQUEST (Client gửi lên Server để tạo phiên đấu giá mới).
 */
public class CreateAuctionRequestPayload implements Serializable {
    private static final long serialVersionUID = 1L;

    private String itemName;
    private String itemCategory; // "ART", "ELECTRONICS", "VEHICLE"
    private String description;
    private BigDecimal startingPrice;
    private BigDecimal minimumIncrement;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private String sellerId;
    // Tạo phiên cho sản phẩm có sẵn trong kho của Seller (đã thêm bằng ADD_ITEM).
    // null thì server tạo sản phẩm mới từ itemName/itemCategory/startingPrice.
    private String itemId;
    // Bật chống bid phút chót cho phiên này.
    private boolean antiSnipingEnabled;

    // Constructor rỗng. Ai gọi: SellerDashboardController.createAuction() rồi set từng trường.
    public CreateAuctionRequestPayload() {
    }

    // Constructor đầy đủ (dùng trong test). Server đọc payload ở ClientHandler.handleCreateAuction.
    public CreateAuctionRequestPayload(
            String itemName,
            String itemCategory,
            String description,
            BigDecimal startingPrice,
            BigDecimal minimumIncrement,
            LocalDateTime startTime,
            LocalDateTime endTime,
            String sellerId) {
        this.itemName = itemName;
        this.itemCategory = itemCategory;
        this.description = description;
        this.startingPrice = startingPrice;
        this.minimumIncrement = minimumIncrement;
        this.startTime = startTime;
        this.endTime = endTime;
        this.sellerId = sellerId;
    }

    // getItemId() - trả về mã sản phẩm.
    public String getItemId() {
        return itemId;
    }

    // setItemId() - gán mã sản phẩm.
    public void setItemId(String itemId) {
        this.itemId = itemId;
    }

    // isAntiSnipingEnabled() - hỏi: có bật chống bắn tỉa (gia hạn khi đặt giá sát giờ) không.
    public boolean isAntiSnipingEnabled() {
        return antiSnipingEnabled;
    }

    // setAntiSnipingEnabled() - gán có bật chống bắn tỉa (gia hạn khi đặt giá sát giờ) không.
    public void setAntiSnipingEnabled(boolean antiSnipingEnabled) {
        this.antiSnipingEnabled = antiSnipingEnabled;
    }

    // getItemName() - trả về tên sản phẩm.
    public String getItemName() {
        return itemName;
    }

    // setItemName() - gán tên sản phẩm.
    public void setItemName(String itemName) {
        this.itemName = itemName;
    }

    // getItemCategory() - trả về loại sản phẩm.
    public String getItemCategory() {
        return itemCategory;
    }

    // setItemCategory() - gán loại sản phẩm.
    public void setItemCategory(String itemCategory) {
        this.itemCategory = itemCategory;
    }

    // getDescription() - trả về mô tả.
    public String getDescription() {
        return description;
    }

    // setDescription() - gán mô tả.
    public void setDescription(String description) {
        this.description = description;
    }

    // getStartingPrice() - trả về giá khởi điểm.
    public BigDecimal getStartingPrice() {
        return startingPrice;
    }

    // setStartingPrice() - gán giá khởi điểm.
    public void setStartingPrice(BigDecimal startingPrice) {
        this.startingPrice = startingPrice;
    }

    // getMinimumIncrement() - trả về bước giá tối thiểu.
    public BigDecimal getMinimumIncrement() {
        return minimumIncrement;
    }

    // setMinimumIncrement() - gán bước giá tối thiểu.
    public void setMinimumIncrement(BigDecimal minimumIncrement) {
        this.minimumIncrement = minimumIncrement;
    }

    // getStartTime() - trả về giờ bắt đầu phiên.
    public LocalDateTime getStartTime() {
        return startTime;
    }

    // setStartTime() - gán giờ bắt đầu phiên.
    public void setStartTime(LocalDateTime startTime) {
        this.startTime = startTime;
    }

    // getEndTime() - trả về giờ kết thúc phiên.
    public LocalDateTime getEndTime() {
        return endTime;
    }

    // setEndTime() - gán giờ kết thúc phiên.
    public void setEndTime(LocalDateTime endTime) {
        this.endTime = endTime;
    }

    // getSellerId() - trả về mã người bán.
    public String getSellerId() {
        return sellerId;
    }

    // setSellerId() - gán mã người bán.
    public void setSellerId(String sellerId) {
        this.sellerId = sellerId;
    }

    // toString() - chuỗi tóm tắt để in log.
    @Override
    public String toString() {
        return "CreateAuctionRequestPayload{" +
                "itemName='" + itemName + '\'' +
                ", itemCategory='" + itemCategory + '\'' +
                ", startingPrice=" + startingPrice +
                ", minimumIncrement=" + minimumIncrement +
                ", startTime=" + startTime +
                ", endTime=" + endTime +
                ", sellerId='" + sellerId + '\'' +
                '}';
    }
}

