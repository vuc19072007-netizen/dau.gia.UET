package factory;
import model.item.Vehicle;
import model.item.Item;
import java.math.BigDecimal;

// [TIEU CHI 3 - Design Pattern] FACTORY METHOD: nhà máy cụ thể, tạo Vehicle.
public class VehicleFactory extends ItemFactory {
    // createItem() - tạo Vehicle mới (id tự sinh). Ai gọi: ItemFactory.getFactory(VEHICLE).createItem(...).
    public Item createItem(String name, BigDecimal startingPrice) {
        return new Vehicle(name, startingPrice);
    }
    // createItemById() - tạo Vehicle với id cho sẵn.
    public Item createItemById(String id, String name, BigDecimal startingPrice) {
        return new Vehicle(id, name, startingPrice);
    }
}
