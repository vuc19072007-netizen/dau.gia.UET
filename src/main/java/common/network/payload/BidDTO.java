package common.network.payload;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

import model.auction.Bid;

/**
 * Một dòng trong lịch sử đặt giá, gửi qua mạng.
 */
public class BidDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String bidderId;
    private final String bidderName;
    private final BigDecimal amount;
    private final LocalDateTime time;

    // Constructor. Ai gọi: fromBid(), và LiveAuctionController.onNewBid() (thêm dòng lịch sử từ thông báo realtime).
    public BidDTO(String bidderId, String bidderName, BigDecimal amount, LocalDateTime time) {
        this.bidderId = bidderId;
        this.bidderName = bidderName;
        this.amount = amount;
        this.time = time;
    }

    // fromBid() - chép một Bid (model) sang DTO: id + tên người đặt, số tiền, thời điểm. Ai gọi: AuctionDTO.detailOf().
    public static BidDTO fromBid(Bid bid) {
        return new BidDTO(
                bid.getBidder().getId(),
                bid.getBidder().getName(),
                bid.getAmount(),
                bid.getCreatedAt());
    }

    // getBidderId() - trả về mã người đặt giá.
    public String getBidderId() {
        return bidderId;
    }

    // getBidderName() - trả về tên người đặt giá.
    public String getBidderName() {
        return bidderName;
    }

    // getAmount() - trả về số tiền đặt.
    public BigDecimal getAmount() {
        return amount;
    }

    // getTime() - trả về thời điểm đặt.
    public LocalDateTime getTime() {
        return time;
    }
}
