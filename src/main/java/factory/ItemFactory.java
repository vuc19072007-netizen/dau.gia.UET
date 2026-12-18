package factory;
import model.item.Item;
import model.item.ItemType;
import java.math.BigDecimal;

// [TIEU CHI 3 - Design Pattern] FACTORY METHOD: lớp nhà máy trừu tượng, createItem() là phương thức nhà máy.
public abstract class ItemFactory {
    // createItem() - PHƯƠNG THỨC NHÀ MÁY: mỗi nhà máy con tạo đúng lớp con của mình. Ai gọi: AuctionManager (thêm sản phẩm).
    public abstract Item createItem(String name, BigDecimal startingPrice);
    // createItemById() - như createItem nhưng dùng id cho sẵn (tạo lại sản phẩm đã có mã).
    public abstract Item createItemById(String id, String name, BigDecimal startingPrice);
    // [TIEU CHI 3 - Design Pattern] FACTORY METHOD: chọn nhà máy cụ thể theo loại sản phẩm.
    public static ItemFactory getFactory(ItemType type) {
        if (type == null) {
            throw new IllegalArgumentException(
                    "Loại sản phẩm không được null");
        }
        switch (type) {
            case VEHICLE: return new VehicleFactory();
            case ART: return new ArtFactory();
            case ELECTRONICS: return new ElectronicsFactory();
            default: throw new IllegalArgumentException("Unsupported item type");
        }
    }
}
