package common.network.payload;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Payload cho AUCTION_CLOSED_NOTIFICATION (Server broadcast khi phiên đấu giá kết thúc hoặc đóng).
 */
public class AuctionClosedNotificationPayload implements Serializable {
    private static final long serialVersionUID = 1L;

    private String auctionId;
    private String winnerId;
    private String winnerName;
    private BigDecimal finalPrice;
    private LocalDateTime closedAt;
    private String status; // "FINISHED", "CANCELED", "PAID"

    // Constructor rỗng (cần cho serialization/test).
    public AuctionClosedNotificationPayload() {
    }

    /*
     * Constructor đầy đủ. Ai gọi: AuctionNetworkBroadcaster.broadcastAuctionClosed() khi
     * phiên hết giờ hoặc bị hủy -> gửi AUCTION_CLOSED_NOTIFICATION -> client nhận ở
     * AuctionEventListener.onAuctionClosed (LiveAuctionController hiện kết quả).
     */
    public AuctionClosedNotificationPayload(
            String auctionId,
            String winnerId,
            String winnerName,
            BigDecimal finalPrice,
            LocalDateTime closedAt,
            String status) {
        this.auctionId = auctionId;
        this.winnerId = winnerId;
        this.winnerName = winnerName;
        this.finalPrice = finalPrice;
        this.closedAt = closedAt;
        this.status = status;
    }

    // getAuctionId() - trả về mã phiên đấu giá.
    public String getAuctionId() {
        return auctionId;
    }

    // setAuctionId() - gán mã phiên đấu giá.
    public void setAuctionId(String auctionId) {
        this.auctionId = auctionId;
    }

    // getWinnerId() - trả về mã người thắng (null nếu không ai đặt).
    public String getWinnerId() {
        return winnerId;
    }

    // setWinnerId() - gán mã người thắng (null nếu không ai đặt).
    public void setWinnerId(String winnerId) {
        this.winnerId = winnerId;
    }

    // getWinnerName() - trả về tên người thắng.
    public String getWinnerName() {
        return winnerName;
    }

    // setWinnerName() - gán tên người thắng.
    public void setWinnerName(String winnerName) {
        this.winnerName = winnerName;
    }

    // getFinalPrice() - trả về giá chốt cuối cùng.
    public BigDecimal getFinalPrice() {
        return finalPrice;
    }

    // setFinalPrice() - gán giá chốt cuối cùng.
    public void setFinalPrice(BigDecimal finalPrice) {
        this.finalPrice = finalPrice;
    }

    // getClosedAt() - trả về thời điểm phiên đóng.
    public LocalDateTime getClosedAt() {
        return closedAt;
    }

    // setClosedAt() - gán thời điểm phiên đóng.
    public void setClosedAt(LocalDateTime closedAt) {
        this.closedAt = closedAt;
    }

    // getStatus() - trả về trạng thái.
    public String getStatus() {
        return status;
    }

    // setStatus() - gán trạng thái.
    public void setStatus(String status) {
        this.status = status;
    }

    // toString() - chuỗi tóm tắt để in log.
    @Override
    public String toString() {
        return "AuctionClosedNotificationPayload{" +
                "auctionId='" + auctionId + '\'' +
                ", winnerName='" + winnerName + '\'' +
                ", finalPrice=" + finalPrice +
                ", closedAt=" + closedAt +
                ", status='" + status + '\'' +
                '}';
    }
}

