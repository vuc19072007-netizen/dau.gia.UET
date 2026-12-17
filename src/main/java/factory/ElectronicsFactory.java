package factory;
import model.item.Electronics;
import model.item.Item;
import java.math.BigDecimal;

// [TIEU CHI 3 - Design Pattern] FACTORY METHOD: nhà máy cụ thể, tạo Electronics.
public class ElectronicsFactory extends ItemFactory {
    public Item createItem(String name, BigDecimal startingPrice) {
        return new Electronics(name, startingPrice);
    }
    public Item createItemById(String id, String name, BigDecimal startingPrice) {
        return new Electronics(id, name, startingPrice);
    }
}
