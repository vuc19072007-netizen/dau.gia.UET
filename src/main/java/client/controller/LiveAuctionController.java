package client.controller;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import client.network.AuctionEventListener;
import client.util.Formats;
import client.view.NavigationManager;
import common.network.payload.AuctionClosedNotificationPayload;
import common.network.payload.AuctionDTO;
import common.network.payload.BidDTO;
import common.network.payload.BidNotificationPayload;
import common.network.payload.UserDTO;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import model.auction.AuctionStatus;

/**
 * Màn hình đấu giá trực tiếp của một phiên.
 * <p>
 * - Mở màn hình: xin chi tiết phiên (kèm lịch sử) từ server.
 * - Người khác đặt giá: server phát NEW_BID_NOTIFICATION, màn hình cập nhật giá,
 *   lịch sử và biểu đồ ngay, không cần tải lại.
 * - Đồng hồ đếm ngược chạy bằng Timeline mỗi giây trên luồng giao diện.
 * - Hết giờ hoặc phiên đóng: khóa nút đặt giá, hiện kết quả, người thắng thấy
 *   nút Thanh toán.
 */
// [TIEU CHI 10 - MVC + DAO] Controller màn hình phiên đang diễn ra (View: live_auction.fxml).
// [TIEU CHI 8 - Realtime] Cài AuctionEventListener để nhận cập nhật realtime.
public class LiveAuctionController extends BaseController implements AuctionEventListener {
    @FXML
    private Label titleLabel;
    @FXML
    private Label balanceLabel;
    @FXML
    private Label categoryLabel;
    @FXML
    private Label detailsLabel;
    @FXML
    private Label descriptionLabel;
    @FXML
    private Label sellerLabel;
    @FXML
    private Label timeLabel;
    @FXML
    private Label statusLabel;
    @FXML
    private Label countdownLabel;
    @FXML
    private Label priceLabel;
    @FXML
    private Label leaderLabel;
    @FXML
    private Label minimumLabel;
    @FXML
    private Label antiSnipingLabel;
    @FXML
    private VBox bidBox;
    @FXML
    private TextField amountField;
    @FXML
    private Button bidButton;
    @FXML
    private TextField autoMaxField;
    @FXML
    private TextField autoStepField;
    @FXML
    private Button autoOnButton;
    @FXML
    private Button autoOffButton;
    @FXML
    private Label autoStatusLabel;
    @FXML
    private Button payButton;
    @FXML
    private Button cancelButton;
    @FXML
    private Label messageLabel;
    // [TIEU CHI 16 - Bid History Visualization] Biểu đồ đường diễn biến giá (khai báo trong live_auction.fxml).
    @FXML
    private LineChart<String, Number> priceChart;
    @FXML
    private TableView<BidDTO> historyTable;
    @FXML
    private TableColumn<BidDTO, String> historyTimeColumn;
    @FXML
    private TableColumn<BidDTO, String> historyBidderColumn;
    @FXML
    private TableColumn<BidDTO, String> historyAmountColumn;

    private String auctionId;
    private AuctionDTO auction;
    private final ObservableList<BidDTO> history = FXCollections.observableArrayList();
    private final XYChart.Series<String, Number> series = new XYChart.Series<>();
    private Timeline clock;

    /*
     * initialize() - FXMLLoader tự gọi sau khi gắn xong các @FXML của live_auction.fxml.
     * Làm gì : gắn 3 cột bảng lịch sử (giờ, người đặt, số tiền), cho bảng dùng danh sách
     *          history, và gắn đường biểu đồ series vào LineChart priceChart.
     */
    @FXML
    private void initialize() {
        AuctionListController.bind(historyTimeColumn, bid -> Formats.time(bid.getTime()));
        AuctionListController.bind(historyBidderColumn, BidDTO::getBidderName);
        AuctionListController.bind(historyAmountColumn, bid -> Formats.money(bid.getAmount()));
        historyTable.setItems(history);
        priceChart.getData().add(series);
    }

    /*
     * onShow() - màn hình đấu giá vừa mở.
     * Ai gọi : NavigationManager.show(LIVE_AUCTION, mãPhiên) từ AuctionListController
     *          (nút "Xem phiên"/nháy đúp) hoặc SellerDashboardController.viewAuction().
     * Làm gì : nhớ mã phiên; đăng ký nhận sự kiện realtime (addEventListener);
     *          tạo Timeline mỗi 1 giây gọi tick() (đồng hồ đếm ngược); tải chi tiết
     *          phiên (loadDetail) và số dư (refreshProfile).
     */
    @Override
    public void onShow(Object parameter) {
        auctionId = (String) parameter;
        client().addEventListener(this);

        // Đồng hồ đếm ngược: mỗi giây vẽ lại thời gian còn lại và trạng thái nút.
        clock = new Timeline(new KeyFrame(Duration.seconds(1), event -> tick()));
        clock.setCycleCount(Timeline.INDEFINITE);
        clock.play();

        loadDetail();
        refreshProfile();
    }

    /*
     * onHide() - rời màn hình: dừng Timeline và gỡ listener realtime.
     * Ai gọi : NavigationManager.show() khi chuyển sang màn hình khác (ví dụ nút "← Danh sách").
     */
    @Override
    public void onHide() {
        if (clock != null) {
            clock.stop();
        }
        if (client() != null) {
            client().removeEventListener(this);
        }
    }

    /*
     * loadDetail() - tải chi tiết phiên kèm toàn bộ lịch sử đặt giá.
     * Luồng  : AuctionClient.getAuctionDetail (GET_AUCTION_DETAIL_REQUEST)
     *          -> ClientHandler.handleGetAuctionDetail -> AuctionDTO (có lịch sử,
     *          mức auto-bid của chính mình) -> render().
     * Ai gọi : onShow, sau khi bật/tắt auto-bid, hủy phiên, và khi có AUCTION_UPDATED.
     */
    private void loadDetail() {
        request(() -> client().getAuctionDetail(auctionId), payload -> render((AuctionDTO) payload), messageLabel);
    }

    /*
     * refreshProfile() - hỏi server số dư mới: "Khả dụng ... · Đang giữ ...".
     * Luồng  : AuctionClient.refreshProfile (GET_PROFILE_REQUEST) -> handleGetProfile -> UserDTO.
     * Ai gọi : onShow, sau khi đặt giá / bật auto-bid, khi có lượt đặt mới (có thể mình
     *          bị vượt giá, tiền được trả lại) khi phiên kết thúc, và sau khi bấm Thanh toán (tiền bị trừ).
     *          Admin, người không có ví: ẩn nhãn, không gọi server.
     */
    private void refreshProfile() {
        UserDTO user = user();
        if (user == null || user.getBalance() == null) {
            balanceLabel.setVisible(false);
            return;
        }
        request(() -> client().refreshProfile(), payload -> {
            UserDTO fresh = (UserDTO) payload;
            balanceLabel.setText("Khả dụng: " + Formats.money(fresh.getAvailableBalance())
                    + " · Đang giữ: " + Formats.money(fresh.getLockedBalance()));
        }, messageLabel);
    }

    // Đổ toàn bộ dữ liệu phiên lên giao diện.
    // Ai gọi: loadDetail(). Sau khi đổ xong gọi renderPrice() và updateControls().
    private void render(AuctionDTO detail) {
        this.auction = detail;
        titleLabel.setText(detail.getItemName());
        categoryLabel.setText(detail.getItemCategory());
        detailsLabel.setText(detail.getItemDetails() == null ? "" : detail.getItemDetails());
        descriptionLabel.setText(detail.getItemDescription() == null ? "" : detail.getItemDescription());
        sellerLabel.setText("Người bán: " + detail.getSellerName());
        timeLabel.setText("Mở: " + Formats.dateTime(detail.getStartTime())
                + "  ·  Đóng: " + Formats.dateTime(detail.getEndTime()));
        antiSnipingLabel.setText(detail.isAntiSnipingEnabled()
                ? "Chống bid phút chót: đặt giá trong 30 giây cuối sẽ gia hạn thêm 30 giây."
                : "");

        history.setAll(detail.getBidHistory());
        FXCollections.reverse(history);
        rebuildChart();

        BigDecimal autoMax = detail.getMyAutoBidMax();
        autoStatusLabel.setText(autoMax == null ? "Đang tắt" : "Đang bật, tối đa " + Formats.money(autoMax));
        if (autoStepField.getText() == null || autoStepField.getText().isBlank()) {
            autoStepField.setText(detail.getMinimumIncrement().toPlainString());
        }

        renderPrice();
        updateControls();
    }

    /*
     * renderPrice() - vẽ lại khu giá: giá hiện tại, người dẫn đầu ("(bạn)" nếu là mình),
     * bước giá, giá tối thiểu tiếp theo, và điền sẵn số đó vào ô nhập.
     * Ai gọi : render() và onNewBid().
     */
    private void renderPrice() {
        priceLabel.setText(Formats.money(auction.getCurrentPrice()));
        leaderLabel.setText(auction.getHighestBidderName() == null
                ? "Chưa có ai đặt giá"
                : "Dẫn đầu: " + auction.getHighestBidderName() + (isMeLeading() ? " (bạn)" : ""));
        minimumLabel.setText("Bước giá " + Formats.money(auction.getMinimumIncrement())
                + " · Giá tối thiểu tiếp theo " + Formats.money(auction.getMinimumNextBid()));
        amountField.setText(auction.getMinimumNextBid().toPlainString());
    }

    // Biểu đồ: điểm đầu là giá khởi điểm, mỗi lượt đặt thêm một điểm.
    // [TIEU CHI 16 - Bid History Visualization] Vẽ lại biểu đồ từ toàn bộ lịch sử khi mở màn hình.
    // Ai gọi: render(). Duyệt lịch sử từ cũ tới mới (history đang mới nhất ở đầu).
    private void rebuildChart() {
        series.getData().clear();
        series.getData().add(new XYChart.Data<>("Khởi điểm", auction.getStartingPrice()));
        for (int i = history.size() - 1; i >= 0; i--) {
            addChartPoint(history.get(i));
        }
    }

    // [TIEU CHI 16 - Bid History Visualization] Thêm một điểm vào biểu đồ cho mỗi lượt đặt giá.
    // Ai gọi: rebuildChart() (lúc mở màn hình) và onNewBid() (mỗi lượt đặt mới realtime).
    private void addChartPoint(BidDTO bid) {
        // Thêm số thứ tự để hai lượt cùng một giây vẫn là hai điểm riêng.
        String label = Formats.time(bid.getTime()) + " #" + series.getData().size();
        series.getData().add(new XYChart.Data<>(label, bid.getAmount()));
    }

    // isMeLeading() - true nếu người đang đăng nhập là người dẫn đầu (so theo id). Ai gọi: renderPrice().
    private boolean isMeLeading() {
        UserDTO user = user();
        return user != null && auction != null && user.getId().equals(auction.getHighestBidderId());
    }

    // timeLeft() - true nếu chưa tới giờ kết thúc. Ai gọi: updateControls() để khóa nút khi hết giờ.
    private boolean timeLeft() {
        return auction.getEndTime() != null && LocalDateTime.now().isBefore(auction.getEndTime());
    }

    /*
     * tick() - "nhịp" đồng hồ đếm ngược, chạy mỗi giây.
     * Ai gọi : Timeline tạo trong onShow(). Timeline chạy trên luồng giao diện nên sửa
     *          nhãn trực tiếp, không cần Platform.runLater.
     * Làm gì : phiên OPEN hiện "Mở sau ...", còn lại hiện thời gian tới lúc đóng;
     *          rồi updateControls() để hết giờ là nút đặt giá tự khóa.
     */
    private void tick() {
        if (auction == null) {
            return;
        }
        countdownLabel.setText(auction.getStatus() == AuctionStatus.OPEN
                ? "Mở sau " + Formats.countdown(auction.getStartTime())
                : Formats.countdown(auction.getEndTime()));
        updateControls();
    }

    // Bật/tắt nút theo vai trò, trạng thái phiên và thời gian còn lại.
    /*
     * Ai gọi : render(), tick() mỗi giây, onNewBid().
     * Luật   : chỉ Bidder thấy khu đặt giá; chỉ bấm được khi RUNNING và còn giờ;
     *          nút Tắt tự động chỉ bật khi đang có auto-bid; nút Hủy phiên chỉ hiện
     *          cho người bán sở hữu phiên hoặc Admin, khi phiên OPEN/RUNNING hoặc FINISHED
     *          có người thắng mà chưa thanh toán; nút Thanh toán chỉ hiện cho người
     *          thắng (Bidder dẫn đầu) khi phiên FINISHED.
     *          Đây chỉ là giao diện; server vẫn kiểm tra lại mọi luật.
     */
    private void updateControls() {
        UserDTO user = user();
        AuctionStatus status = auction.getStatus();
        statusLabel.setText(Formats.status(status));

        boolean bidder = user != null && user.isBidder();
        boolean canBid = bidder && status == AuctionStatus.RUNNING && timeLeft();
        bidBox.setVisible(bidder);
        bidBox.setManaged(bidder);
        bidButton.setDisable(!canBid);
        amountField.setDisable(!canBid);
        autoOnButton.setDisable(!canBid);
        autoOffButton.setDisable(!canBid || auction.getMyAutoBidMax() == null);

        boolean canPay = bidder && status == AuctionStatus.FINISHED && isMeLeading();
        payButton.setVisible(canPay);
        payButton.setManaged(canPay);

        boolean owner = user != null && user.isSeller() && user.getId().equals(auction.getSellerId());
        boolean admin = user != null && user.isAdmin();
        boolean cancellable = status == AuctionStatus.OPEN || status == AuctionStatus.RUNNING
                || (status == AuctionStatus.FINISHED && auction.getHighestBidderId() != null);
        boolean canCancel = (owner || admin) && cancellable;
        cancelButton.setVisible(canCancel);
        cancelButton.setManaged(canCancel);
    }

    // [TIEU CHI 5 - Chức năng đấu giá] Người dùng bấm 'Đặt giá' -> gửi yêu cầu lên server.
    /*
     * placeBid() - nút "Đặt giá" (live_auction.fxml: onAction="#placeBid"; Enter ở ô số tiền cũng gọi).
     * Luồng  : Formats.parseMoney (sai thì báo lỗi, dừng) -> khóa nút -> luồng nền:
     *          AuctionClient.placeBid (PLACE_BID_REQUEST) -> ClientHandler.handlePlaceBid
     *          (lấy Bidder từ kết nối đã đăng nhập) -> AuctionManager.getAuction
     *          -> Auction.placeBid: khóa bidLock -> validateBidder / validateAuctionAcceptsBids
     *          / validateAmount -> recordBid -> moveReservedFunds (khóa tiền mình, trả
     *          tiền người dẫn đầu cũ) -> applyAntiSniping -> resolveAutoBids -> mở khóa
     *          -> notifyObservers -> AuctionNetworkBroadcaster.onNewBid -> broadcast
     *          NEW_BID_NOTIFICATION -> MỌI client (kể cả mình) chạy onNewBid() bên dưới.
     *          Phản hồi ACTION_SUCCESS -> "Đặt giá ... thành công" + refreshProfile.
     * Lỗi    : giá thấp, thiếu tiền, phiên đã đóng... -> server trả ACTION_FAILED kèm lý do,
     *          request() hiện lên messageLabel. Nút được bật lại ở lần updateControls sau.
     */
    @FXML
    private void placeBid() {
        BigDecimal amount;
        try {
            amount = Formats.parseMoney(amountField.getText());
        } catch (IllegalArgumentException error) {
            showError(messageLabel, error.getMessage());
            return;
        }
        bidButton.setDisable(true);
        request(() -> client().placeBid(auctionId, user().getId(), amount), payload -> {
            showSuccess(messageLabel, "Đặt giá " + Formats.money(amount) + " thành công");
            refreshProfile();
        }, messageLabel);
    }

    // [TIEU CHI 14 - Auto-Bidding] Người dùng bật đấu giá tự động.
    /*
     * enableAutoBid() - nút "Bật tự động" (live_auction.fxml: #enableAutoBid).
     * Luồng  : đọc giá tối đa + bước tự động -> AuctionClient.setAutoBid
     *          (SET_AUTO_BID_REQUEST, AutoBidRequestPayload) -> ClientHandler.handleSetAutoBid
     *          -> findAuction -> Auction.registerAutoBid: thêm/thay AutoBid trong
     *          PriorityQueue rồi resolveAutoBids có thể đặt giá ngay (có lượt mới thì
     *          broadcast NEW_BID như đặt tay) -> "Đã bật đấu giá tự động..." -> loadDetail
     *          + refreshProfile. Không đủ tiền cho lượt kế tiếp thì báo không bật được.
     */
    @FXML
    private void enableAutoBid() {
        BigDecimal max;
        BigDecimal step;
        try {
            max = Formats.parseMoney(autoMaxField.getText());
            step = Formats.parseMoney(autoStepField.getText());
        } catch (IllegalArgumentException error) {
            showError(messageLabel, error.getMessage());
            return;
        }
        request(() -> client().setAutoBid(auctionId, max, step), payload -> {
            showSuccess(messageLabel, String.valueOf(payload));
            loadDetail();
            refreshProfile();
        }, messageLabel);
    }

    /*
     * disableAutoBid() - nút "Tắt" (live_auction.fxml: #disableAutoBid).
     * Luồng  : AuctionClient.cancelAutoBid (CANCEL_AUTO_BID_REQUEST) -> ClientHandler.handleCancelAutoBid
     *          -> Auction.cancelAutoBid(id) xóa cấu hình khỏi PriorityQueue
     *          -> "Đã tắt đấu giá tự động" -> loadDetail(). Giá đã đặt vẫn giữ nguyên.
     */
    @FXML
    private void disableAutoBid() {
        request(() -> client().cancelAutoBid(auctionId), payload -> {
            showSuccess(messageLabel, String.valueOf(payload));
            loadDetail();
        }, messageLabel);
    }

    /*
     * pay() - nút "Thanh toán" (live_auction.fxml: #pay). Chỉ hiện cho người thắng khi phiên FINISHED.
     * Luồng  : AuctionClient.payAuction (PAY_AUCTION_REQUEST) -> ClientHandler.handlePayAuction
     *          -> AuctionManager.getAuction -> Auction.payAuction(bidder): khóa bidLock, kiểm tra
     *          phiên FINISHED + đúng người thắng + tài khoản không bị khóa -> trừ tiền đã khóa
     *          của người thắng, cộng cho người bán (deposit), sản phẩm SOLD, phiên PAID
     *          -> notifyObservers -> Broadcaster gửi AUCTION_UPDATED -> "Thanh toán phiên đấu giá
     *          thành công!" -> loadDetail + refreshProfile (số dư giảm).
     * Lỗi    : không phải người thắng, phiên chưa kết thúc hoặc đã thanh toán -> ACTION_FAILED.
     */
    @FXML
    private void pay() {
        request(() -> client().payAuction(auctionId), payload -> {
            showSuccess(messageLabel, String.valueOf(payload));
            loadDetail();
            refreshProfile();
        }, messageLabel);
    }

    /*
     * cancelAuction() - nút "Hủy phiên" (live_auction.fxml: #cancelAuction), chỉ chủ phiên / Admin thấy.
     * Luồng  : hộp thoại xác nhận (Cancel thì dừng) -> AuctionClient.cancelAuction
     *          (CANCEL_AUCTION_REQUEST) -> ClientHandler.handleCancelAuction
     *          -> AuctionManager.getAuction -> Auction.cancelAuction(User): kiểm tra là
     *          người bán sở hữu hoặc Admin -> cancelAuction() private: hoàn tiền người
     *          dẫn đầu (releaseAuctionFunds), sản phẩm + phiên CANCELED, xóa auto-bid
     *          -> notifyObservers -> Broadcaster gửi AUCTION_UPDATED + AUCTION_CLOSED("CANCELED")
     *          cho mọi client -> phản hồi ACTION_SUCCESS -> thông báo + loadDetail().
     * Lỗi    : phiên đã thanh toán (PAID), đã hủy, hoặc FINISHED không ai đặt -> server báo không hủy được.
     *          (FINISHED có người thắng nhưng chưa trả tiền thì vẫn hủy được, tiền được hoàn.)
     */
    @FXML
    private void cancelAuction() {
        if (!confirm("Hủy phiên này? Tiền đang giữ sẽ được hoàn cho người đặt giá.")) {
            return;
        }
        request(() -> client().cancelAuction(auctionId), payload -> {
            showSuccess(messageLabel, String.valueOf(payload));
            loadDetail();
        }, messageLabel);
    }

    // back() - nút "← Danh sách" (#back): onHide() màn hình này rồi mở lại AuctionListController.
    @FXML
    private void back() {
        navigation.show(NavigationManager.AUCTION_LIST);
    }

    // ===================== Sự kiện realtime (luồng mạng) =====================

    // [TIEU CHI 8 - Realtime] Nhận lượt đặt mới từ server -> Platform.runLater cập nhật giá, lịch sử, biểu đồ.
    // [TIEU CHI 16 - Bid History Visualization] Thêm điểm mới vào biểu đồ (addChartPoint).
    /*
     * Ai gọi : AuctionClient.handleBroadcast trên luồng mạng "client-network-listener".
     * Bỏ qua sự kiện của phiên khác. Phải dùng Platform.runLater vì chỉ luồng giao diện
     * được sửa control.
     */
    @Override
    public void onNewBid(BidNotificationPayload bid) {
        if (!bid.getAuctionId().equals(auctionId)) {
            return;
        }
        Platform.runLater(() -> {
            if (auction == null) {
                return;
            }
            BidDTO row = new BidDTO(bid.getBidderId(), bid.getBidderName(), bid.getAmount(), bid.getTimestamp());
            history.add(0, row);
            addChartPoint(row);

            auction.setCurrentPrice(bid.getNewCurrentPrice());
            auction.setHighestBidderId(bid.getBidderId());
            auction.setHighestBidderName(bid.getBidderName());
            // [TIEU CHI 15 - Anti-sniping] Phiên được gia hạn -> hiện giờ đóng mới kèm '(đã gia hạn)'.
            if (bid.getEndTime() != null && !bid.getEndTime().equals(auction.getEndTime())) {
                auction.setEndTime(bid.getEndTime());
                timeLabel.setText("Mở: " + Formats.dateTime(auction.getStartTime())
                        + "  ·  Đóng: " + Formats.dateTime(auction.getEndTime()) + " (đã gia hạn)");
            }
            renderPrice();
            updateControls();
            refreshProfile();
        });
    }

    /*
     * onAuctionClosed() - sự kiện: phiên này kết thúc hoặc bị hủy.
     * Ai gọi : AuctionClient.handleBroadcast khi nhận AUCTION_CLOSED_NOTIFICATION
     *          (Broadcaster gửi khi hết giờ hoặc khi phiên bị hủy).
     * Làm gì : hiện kết quả (bị hủy / không người thắng / người thắng + giá) rồi tải lại số dư.
     *          Tiền CHƯA bị trừ: người thắng phải bấm nút "Thanh toán" (pay()).
     */
    @Override
    public void onAuctionClosed(AuctionClosedNotificationPayload closed) {
        if (!closed.getAuctionId().equals(auctionId)) {
            return;
        }
        Platform.runLater(() -> {
            String result = "CANCELED".equals(closed.getStatus())
                    ? "Phiên đã bị hủy."
                    : closed.getWinnerId() == null
                        ? "Phiên kết thúc, không có người thắng."
                        : "Phiên kết thúc. Người thắng: " + closed.getWinnerName()
                            + " với giá " + Formats.money(closed.getFinalPrice());
            showSuccess(messageLabel, result);
            refreshProfile();
        });
    }

    /*
     * onAuctionUpdated() - sự kiện: phiên này đổi trạng thái (OPEN -> RUNNING -> FINISHED, -> PAID khi đã thanh toán, -> CANCELED).
     * Ai gọi : AuctionClient.handleBroadcast khi nhận AUCTION_UPDATED_NOTIFICATION.
     * Làm gì : tải lại chi tiết (loadDetail) để nhãn trạng thái và các nút đúng.
     */
    @Override
    public void onAuctionUpdated(AuctionDTO updated) {
        if (updated.getAuctionId().equals(auctionId)) {
            Platform.runLater(this::loadDetail);
        }
    }
}
