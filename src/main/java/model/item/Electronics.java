package model.item;
import java.math.BigDecimal;
// [TIEU CHI 1 - Thiết kế lớp & cây kế thừa] Electronics kế thừa Item.
public class Electronics extends Item {
    private String brand;
    private String model;
    public Electronics(String name, BigDecimal startingPrice) {
        super(name, startingPrice);
    }
    public Electronics(String id, String name, BigDecimal startingPrice) {
        super(id, name, startingPrice);
    }
    public String getBrand() {
        return brand;
    }
    public void setBrand(String brand) {
        this.brand = brand;
    }
    public String getModel() {
        return model;
    }
    public void setModel(String model) {
        this.model = model;
    }
    
    // [TIEU CHI 2 - OOP] Polymorphism (overriding): Electronics trả "Electronics".
    @Override
    public String getCategory() {
        return "Electronics";
    }
}
