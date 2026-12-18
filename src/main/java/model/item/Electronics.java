package model.item;
import java.math.BigDecimal;
// [TIEU CHI 1 - Thiết kế lớp & cây kế thừa] Electronics kế thừa Item.
public class Electronics extends Item {
    private String brand;
    private String model;
    // Constructor tạo Electronics mới (id tự sinh). Ai gọi: ElectronicsFactory.createItem, ServerLauncher (dữ liệu mẫu).
    public Electronics(String name, BigDecimal startingPrice) {
        super(name, startingPrice);
    }
    // Constructor với id cho sẵn. Ai gọi: ElectronicsFactory.createItemById.
    public Electronics(String id, String name, BigDecimal startingPrice) {
        super(id, name, startingPrice);
    }
    // getBrand() - trả về hãng sản xuất.
    public String getBrand() {
        return brand;
    }
    // setBrand() - gán hãng sản xuất.
    public void setBrand(String brand) {
        this.brand = brand;
    }
    // getModel() - trả về đời máy (model).
    public String getModel() {
        return model;
    }
    // setModel() - gán đời máy (model).
    public void setModel(String model) {
        this.model = model;
    }
    
    // [TIEU CHI 2 - OOP] Polymorphism (overriding): Electronics trả "Electronics".
    @Override
    public String getCategory() {
        return "Electronics";
    }
}
