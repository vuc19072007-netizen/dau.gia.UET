package factory;
import model.item.Electronics;
import model.item.Item;
import java.math.BigDecimal;

// [TIEU CHI 3 - Design Pattern] FACTORY METHOD: nhà máy cụ thể, tạo Electronics.
public class ElectronicsFactory extends ItemFactory {
    // createItem() - tạo Electronics mới (id tự sinh). Ai gọi: ItemFactory.getFactory(ELECTRONICS).createItem(...).
    public Item createItem(String name, BigDecimal startingPrice) {
        return new Electronics(name, startingPrice);
    }
    // createItemById() - tạo Electronics với id cho sẵn.
    public Item createItemById(String id, String name, BigDecimal startingPrice) {
        return new Electronics(id, name, startingPrice);
    }
}
