package common.network.payload;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Payload cho PLACE_BID_REQUEST (Client gửi yêu cầu đặt giá trong phiên).
 */
public class PlaceBidRequestPayload implements Serializable {
    private static final long serialVersionUID = 1L;

    private String auctionId;
    private String bidderId;
    private BigDecimal amount;

    // Constructor rỗng (cần cho serialization/test).
    public PlaceBidRequestPayload() {
    }

    // Constructor. Ai gọi: AuctionClient.placeBid() (nút "Đặt giá"); server đọc ở ClientHandler.handlePlaceBid.
    public PlaceBidRequestPayload(String auctionId, String bidderId, BigDecimal amount) {
        this.auctionId = auctionId;
        this.bidderId = bidderId;
        this.amount = amount;
    }

    // getAuctionId() - trả về mã phiên đấu giá.
    public String getAuctionId() {
        return auctionId;
    }

    // setAuctionId() - gán mã phiên đấu giá.
    public void setAuctionId(String auctionId) {
        this.auctionId = auctionId;
    }

    // getBidderId() - trả về mã người đặt giá.
    public String getBidderId() {
        return bidderId;
    }

    // setBidderId() - gán mã người đặt giá.
    public void setBidderId(String bidderId) {
        this.bidderId = bidderId;
    }

    // getAmount() - trả về số tiền đặt.
    public BigDecimal getAmount() {
        return amount;
    }

    // setAmount() - gán số tiền đặt.
    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    // toString() - chuỗi tóm tắt để in log.
    @Override
    public String toString() {
        return "PlaceBidRequestPayload{" +
                "auctionId='" + auctionId + '\'' +
                ", bidderId='" + bidderId + '\'' +
                ", amount=" + amount +
                '}';
    }
}

