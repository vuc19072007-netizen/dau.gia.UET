package common.network.payload;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Yêu cầu bật đấu giá tự động: tự trả giá thêm increment mỗi lần bị vượt,
 * cho tới khi chạm maxBid.
 */
public class AutoBidRequestPayload implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String auctionId;
    private final BigDecimal maxBid;
    private final BigDecimal increment;

    // Constructor. Ai gọi: AuctionClient.setAutoBid() (nút "Bật tự động"); server đọc ở ClientHandler.handleSetAutoBid.
    public AutoBidRequestPayload(String auctionId, BigDecimal maxBid, BigDecimal increment) {
        this.auctionId = auctionId;
        this.maxBid = maxBid;
        this.increment = increment;
    }

    // getAuctionId() - trả về mã phiên đấu giá.
    public String getAuctionId() {
        return auctionId;
    }

    // getMaxBid() - trả về giá tối đa cho đấu giá tự động.
    public BigDecimal getMaxBid() {
        return maxBid;
    }

    // getIncrement() - trả về bước tăng mỗi lần tự đặt.
    public BigDecimal getIncrement() {
        return increment;
    }
}
