package factory;
import model.item.Art;
import model.item.Item;
import java.math.BigDecimal;

// [TIEU CHI 3 - Design Pattern] FACTORY METHOD: nhà máy cụ thể, tạo Art.
public class ArtFactory extends ItemFactory {
    public Item createItem(String name, BigDecimal startingPrice) {
        return new Art(name, startingPrice);
    }
    public Item createItemById(String id, String name, BigDecimal startingPrice) {
        return new Art(id, name, startingPrice);
    }
}
