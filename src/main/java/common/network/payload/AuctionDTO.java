package common.network.payload;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import model.auction.Auction;
import model.auction.AuctionStatus;
import model.auction.Bid;

/**
 * Data Transfer Object (DTO) biểu diễn một phiên đấu giá để truyền tải an toàn
 * qua mạng mà không phụ thuộc vào các trường concurrency (ReentrantLock) hay danh sách Observer.
 */
// [TIEU CHI 3 - Design Pattern] DTO: chỉ chở dữ liệu cần hiển thị qua mạng, không gửi nguyên đối tượng Auction.
// [TIEU CHI 10 - MVC + DAO] Model phía client trong MVC.
public class AuctionDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String auctionId;
    private String itemId;
    private String itemName;
    private String itemCategory;
    private String itemDescription;
    private BigDecimal startingPrice;
    private BigDecimal currentPrice;
    private BigDecimal minimumIncrement;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private AuctionStatus status;
    private String sellerId;
    private String sellerName;
    private String highestBidderId;
    private String highestBidderName;
    private int bidCount;
    private boolean antiSnipingEnabled;
    // Chỉ điền khi client xin chi tiết một phiên (GET_AUCTION_DETAIL_REQUEST).
    private List<BidDTO> bidHistory = new ArrayList<>();
    // Hạn mức auto-bid của chính người đang xem, null nếu chưa bật.
    private BigDecimal myAutoBidMax;
    private String itemDetails;

    // Constructor rỗng; fromAuction() tạo bằng hàm này rồi set từng trường.
    public AuctionDTO() {
    }

    /*
     * fromAuction() - chép phiên (model, có khóa, observer...) sang DTO gọn để gửi qua mạng.
     * Ai gọi : ClientHandler.handleGetAuctions (danh sách), AuctionNetworkBroadcaster
     *          (AUCTION_UPDATED), detailOf(). Không gửi thẳng Auction vì nó chứa ReentrantLock,
     *          ví tiền người khác, observer mạng...
     */
    public static AuctionDTO fromAuction(Auction auction) {
        if (auction == null) {
            return null;
        }

        AuctionDTO dto = new AuctionDTO();
        dto.setAuctionId(auction.getAuctionId());
        if (auction.getItem() != null) {
            dto.setItemId(auction.getItem().getId());
            dto.setItemName(auction.getItem().getName());
            dto.setItemCategory(auction.getItem().getCategory());
            dto.setItemDescription(auction.getItem().getDescription());
            dto.setStartingPrice(auction.getItem().getStartingPrice());
        }
        dto.setCurrentPrice(auction.getCurrentPrice());
        dto.setMinimumIncrement(auction.getMinimumIncrement());
        dto.setStartTime(auction.getStartTime());
        dto.setEndTime(auction.getEndTime());
        dto.setStatus(auction.getStatus());

        if (auction.getSeller() != null) {
            dto.setSellerId(auction.getSeller().getId());
            dto.setSellerName(auction.getSeller().getName());
        }

        Bid highestBid = auction.getHighestBid();
        if (highestBid != null && highestBid.getBidder() != null) {
            dto.setHighestBidderId(highestBid.getBidder().getId());
            dto.setHighestBidderName(highestBid.getBidder().getName());
        }

        if (auction.getBidHistory() != null) {
            dto.setBidCount(auction.getBidHistory().size());
        }

        dto.antiSnipingEnabled = auction.isAntiSnipingEnabled();
        return dto;
    }

    /*
     * Bản đầy đủ cho màn hình đấu giá trực tiếp: thêm lịch sử đặt giá,
     * thuộc tính riêng của sản phẩm và hạn mức auto-bid của người xem.
     */
    public static AuctionDTO detailOf(Auction auction, String viewerId) {
        AuctionDTO dto = fromAuction(auction);

        if (dto == null) {
            return null;
        }

        List<BidDTO> history = new ArrayList<>();

        for (Bid bid : auction.getBidHistory()) {
            history.add(BidDTO.fromBid(bid));
        }

        dto.bidHistory = history;
        dto.itemDetails = ItemDTO.fromItem(auction.getItem()).getDetails();

        if (viewerId != null) {
            dto.myAutoBidMax = auction.getAutoBidMax(viewerId);
        }

        return dto;
    }

    // Giá tối thiểu cho lượt đặt tiếp theo: giá hiện tại + bước giá.
    public BigDecimal getMinimumNextBid() {
        if (currentPrice == null || minimumIncrement == null) {
            return null;
        }

        return currentPrice.add(minimumIncrement);
    }

    // isAntiSnipingEnabled() - hỏi: có bật chống bắn tỉa (gia hạn khi đặt giá sát giờ) không.
    public boolean isAntiSnipingEnabled() {
        return antiSnipingEnabled;
    }

    // getBidHistory() - trả về lịch sử đặt giá (chỉ có khi lấy chi tiết phiên).
    public List<BidDTO> getBidHistory() {
        return bidHistory;
    }

    // getMyAutoBidMax() - trả về giá tối đa auto-bid của chính người đang xem (null nếu chưa bật).
    public BigDecimal getMyAutoBidMax() {
        return myAutoBidMax;
    }

    // getItemDetails() - trả về thông tin riêng theo loại sản phẩm.
    public String getItemDetails() {
        return itemDetails;
    }

    // getAuctionId() - trả về mã phiên đấu giá.
    public String getAuctionId() {
        return auctionId;
    }

    // setAuctionId() - gán mã phiên đấu giá.
    public void setAuctionId(String auctionId) {
        this.auctionId = auctionId;
    }

    // getItemId() - trả về mã sản phẩm.
    public String getItemId() {
        return itemId;
    }

    // setItemId() - gán mã sản phẩm.
    public void setItemId(String itemId) {
        this.itemId = itemId;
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

    // getItemDescription() - trả về mô tả sản phẩm.
    public String getItemDescription() {
        return itemDescription;
    }

    // setItemDescription() - gán mô tả sản phẩm.
    public void setItemDescription(String itemDescription) {
        this.itemDescription = itemDescription;
    }

    // getStartingPrice() - trả về giá khởi điểm.
    public BigDecimal getStartingPrice() {
        return startingPrice;
    }

    // setStartingPrice() - gán giá khởi điểm.
    public void setStartingPrice(BigDecimal startingPrice) {
        this.startingPrice = startingPrice;
    }

    // getCurrentPrice() - trả về giá hiện tại.
    public BigDecimal getCurrentPrice() {
        return currentPrice;
    }

    // setCurrentPrice() - gán giá hiện tại.
    public void setCurrentPrice(BigDecimal currentPrice) {
        this.currentPrice = currentPrice;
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

    // getStatus() - trả về trạng thái.
    public AuctionStatus getStatus() {
        return status;
    }

    // setStatus() - gán trạng thái.
    public void setStatus(AuctionStatus status) {
        this.status = status;
    }

    // getSellerId() - trả về mã người bán.
    public String getSellerId() {
        return sellerId;
    }

    // setSellerId() - gán mã người bán.
    public void setSellerId(String sellerId) {
        this.sellerId = sellerId;
    }

    // getSellerName() - trả về tên người bán.
    public String getSellerName() {
        return sellerName;
    }

    // setSellerName() - gán tên người bán.
    public void setSellerName(String sellerName) {
        this.sellerName = sellerName;
    }

    // getHighestBidderId() - trả về mã người đang dẫn đầu.
    public String getHighestBidderId() {
        return highestBidderId;
    }

    // setHighestBidderId() - gán mã người đang dẫn đầu.
    public void setHighestBidderId(String highestBidderId) {
        this.highestBidderId = highestBidderId;
    }

    // getHighestBidderName() - trả về tên người đang dẫn đầu.
    public String getHighestBidderName() {
        return highestBidderName;
    }

    // setHighestBidderName() - gán tên người đang dẫn đầu.
    public void setHighestBidderName(String highestBidderName) {
        this.highestBidderName = highestBidderName;
    }

    // getBidCount() - trả về số lượt đặt giá.
    public int getBidCount() {
        return bidCount;
    }

    // setBidCount() - gán số lượt đặt giá.
    public void setBidCount(int bidCount) {
        this.bidCount = bidCount;
    }

    // toString() - chuỗi tóm tắt để in log.
    @Override
    public String toString() {
        return "AuctionDTO{" +
                "auctionId='" + auctionId + '\'' +
                ", itemName='" + itemName + '\'' +
                ", currentPrice=" + currentPrice +
                ", status=" + status +
                '}';
    }
}

