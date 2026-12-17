package model.auction;
import model.user.Bidder;

/*
 * AuctionObserver - interface "người theo dõi" của mẫu OBSERVER.
 * Auction (subject) giữ danh sách observer và gọi 3 hàm dưới đây khi có sự kiện.
 * Lớp cài đặt thật: server.network.AuctionNetworkBroadcaster (gửi sự kiện tới mọi
 * client qua socket); trong test là các lớp ẩn danh (anonymous class).
 * Nhờ interface này, Auction không cần biết gì về mạng hay giao diện.
 * Các hàm được gọi SAU khi Auction đã mở bidLock.
 */
// [TIEU CHI 3 - Design Pattern] OBSERVER: interface người theo dõi phiên.
// [TIEU CHI 8 - Realtime] Nguồn của cập nhật realtime: Auction gọi các hàm này khi có sự kiện.
public interface AuctionObserver {
    // Có lượt đặt giá mới (đặt tay hoặc auto-bid). bid = lượt vừa được ghi nhận.
    void onNewBid(Auction auction, Bid bid);

    // Phiên đổi trạng thái, ví dụ OPEN -> RUNNING, RUNNING -> FINISHED, ... -> CANCELED.
    void onAuctionStatusChanged(Auction auction,AuctionStatus oldStatus,AuctionStatus newStatus);

    // Phiên hết giờ. winner = người thắng, hoặc null nếu không ai đặt giá.
    void onAuctionEnded(Auction auction, Bidder winner);
}
