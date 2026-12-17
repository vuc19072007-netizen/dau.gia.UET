package model.auction;

/*
 * AuctionStatus - các trạng thái của một phiên (enum: tập giá trị cố định).
 * Chuyển trạng thái chỉ xảy ra bên trong Auction, khi đang giữ bidLock.
 */
public enum AuctionStatus {
    // Đã tạo, chưa tới giờ bắt đầu: chưa nhận giá.
    OPEN,
    // Đang diễn ra: nhận đặt giá.
    RUNNING,
    // Hết giờ mà không ai đặt giá: sản phẩm UNSOLD. (Có người thắng thì đi thẳng sang PAID.)
    FINISHED,
    // Hết giờ có người thắng: hệ thống tự trừ tiền đã khóa, chuyển cho người bán. Trạng thái cuối.
    PAID,
    // Bị hủy (người bán/admin hủy, hoặc bỏ lỡ cả khung giờ). Trạng thái cuối.
    CANCELED
}
