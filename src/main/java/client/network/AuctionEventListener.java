package client.network;

import common.network.payload.AuctionClosedNotificationPayload;
import common.network.payload.AuctionDTO;
import common.network.payload.BidNotificationPayload;

/**
 * Interface lắng nghe các sự kiện phát sóng theo thời gian thực (Realtime Broadcast)
 * từ Server tới Client qua kết nối Socket.
 */
// [TIEU CHI 3 - Design Pattern] OBSERVER phía client: màn hình cài interface này để nhận sự kiện.
// [TIEU CHI 8 - Realtime] Nhận lượt đặt mới / phiên đóng / phiên đổi trạng thái.
public interface AuctionEventListener {

    /**
     * Kích hoạt khi có người đặt giá mới trong bất kỳ phiên đấu giá nào.
     */
    void onNewBid(BidNotificationPayload bidNotification);

    /**
     * Kích hoạt khi một phiên đấu giá kết thúc hoặc bị đóng/hủy.
     */
    void onAuctionClosed(AuctionClosedNotificationPayload closedNotification);

    /**
     * Kích hoạt khi một phiên vừa được tạo hoặc đổi trạng thái.
     * default: lớp nào không quan tâm thì không cần viết hàm này.
     */
    default void onAuctionUpdated(AuctionDTO auction) {
    }
}

