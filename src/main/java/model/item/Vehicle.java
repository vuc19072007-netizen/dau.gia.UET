package model.item;
import java.math.BigDecimal;
// [TIEU CHI 1 - Thiết kế lớp & cây kế thừa] Vehicle kế thừa Item.
public class Vehicle extends Item {
    private String manufacturer;
    private int yearMade;
    // Constructor tạo Vehicle mới (id tự sinh). Ai gọi: VehicleFactory.createItem, ServerLauncher (dữ liệu mẫu).
    public Vehicle(String name, BigDecimal startingPrice) {
        super(name, startingPrice);
    }
    // Constructor với id cho sẵn. Ai gọi: VehicleFactory.createItemById.
    public Vehicle(String id, String name, BigDecimal startingPrice) {
        super(id, name, startingPrice);
    }
    // getManufacturer() - trả về hãng sản xuất.
    public String getManufacturer() {
        return manufacturer;
    }
    // setManufacturer() - gán hãng sản xuất.
    public void setManufacturer(String manufacturer) {
        this.manufacturer = manufacturer;
    }
    // getYearMade() - trả về năm sản xuất.
    public int getYearMade() {
        return yearMade;
    }
    // setYearMade() - gán năm sản xuất.
    public void setYearMade(int yearMade) {
        this.yearMade = yearMade;
    }
    
    // [TIEU CHI 2 - OOP] Polymorphism (overriding): Vehicle trả "Vehicle".
    @Override
    public String getCategory() {
        return "Vehicle";
    }
}
