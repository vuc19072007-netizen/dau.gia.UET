package common.network.payload;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Payload cho NEW_BID_NOTIFICATION (Server broadcast đến toàn bộ Client khi có lượt đặt giá mới).
 */
// [TIEU CHI 8 - Realtime] Nội dung thông báo lượt đặt giá mới gửi tới mọi client.
// [TIEU CHI 15 - Anti-sniping] Mang theo endTime mới khi phiên được gia hạn.
public class BidNotificationPayload implements Serializable {
    private static final long serialVersionUID = 1L;

    private String auctionId;
    private String bidId;
    private String bidderId;
    private String bidderName;
    private BigDecimal amount;
    private BigDecimal newCurrentPrice;
    private LocalDateTime timestamp;
    // Giờ kết thúc sau lượt đặt này. Anti-sniping có thể đã gia hạn nên client
    // phải cập nhật đồng hồ đếm ngược theo giá trị này.
    private LocalDateTime endTime;

    // Constructor rỗng (cần cho serialization/test).
    public BidNotificationPayload() {
    }

    /*
     * Constructor đầy đủ. Ai gọi: AuctionNetworkBroadcaster.onNewBid() sau mỗi lượt đặt
     * (tay hoặc tự động) -> gửi NEW_BID_NOTIFICATION -> mọi client nhận ở onNewBid().
     */
    public BidNotificationPayload(
            String auctionId,
            String bidId,
            String bidderId,
            String bidderName,
            BigDecimal amount,
            BigDecimal newCurrentPrice,
            LocalDateTime timestamp) {
        this.auctionId = auctionId;
        this.bidId = bidId;
        this.bidderId = bidderId;
        this.bidderName = bidderName;
        this.amount = amount;
        this.newCurrentPrice = newCurrentPrice;
        this.timestamp = timestamp;
    }

    // getEndTime() - trả về giờ kết thúc phiên.
    public LocalDateTime getEndTime() {
        return endTime;
    }

    // setEndTime() - gán giờ kết thúc phiên.
    public void setEndTime(LocalDateTime endTime) {
        this.endTime = endTime;
    }

    // getAuctionId() - trả về mã phiên đấu giá.
    public String getAuctionId() {
        return auctionId;
    }

    // setAuctionId() - gán mã phiên đấu giá.
    public void setAuctionId(String auctionId) {
        this.auctionId = auctionId;
    }

    // getBidId() - trả về mã lượt đặt giá.
    public String getBidId() {
        return bidId;
    }

    // setBidId() - gán mã lượt đặt giá.
    public void setBidId(String bidId) {
        this.bidId = bidId;
    }

    // getBidderId() - trả về mã người đặt giá.
    public String getBidderId() {
        return bidderId;
    }

    // setBidderId() - gán mã người đặt giá.
    public void setBidderId(String bidderId) {
        this.bidderId = bidderId;
    }

    // getBidderName() - trả về tên người đặt giá.
    public String getBidderName() {
        return bidderName;
    }

    // setBidderName() - gán tên người đặt giá.
    public void setBidderName(String bidderName) {
        this.bidderName = bidderName;
    }

    // getAmount() - trả về số tiền đặt.
    public BigDecimal getAmount() {
        return amount;
    }

    // setAmount() - gán số tiền đặt.
    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    // getNewCurrentPrice() - trả về giá hiện tại mới sau lượt đặt.
    public BigDecimal getNewCurrentPrice() {
        return newCurrentPrice;
    }

    // setNewCurrentPrice() - gán giá hiện tại mới sau lượt đặt.
    public void setNewCurrentPrice(BigDecimal newCurrentPrice) {
        this.newCurrentPrice = newCurrentPrice;
    }

    // getTimestamp() - trả về thời điểm đặt giá.
    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    // setTimestamp() - gán thời điểm đặt giá.
    public void setTimestamp(LocalDateTime timestamp) {
        this.timestamp = timestamp;
    }

    // toString() - chuỗi tóm tắt để in log.
    @Override
    public String toString() {
        return "BidNotificationPayload{" +
                "auctionId='" + auctionId + '\'' +
                ", bidderName='" + bidderName + '\'' +
                ", amount=" + amount +
                ", newCurrentPrice=" + newCurrentPrice +
                ", timestamp=" + timestamp +
                '}';
    }
}

