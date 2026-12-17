package model.item;
import java.math.BigDecimal;
// [TIEU CHI 1 - Thiết kế lớp & cây kế thừa] Vehicle kế thừa Item.
public class Vehicle extends Item {
    private String manufacturer;
    private int yearMade;
    public Vehicle(String name, BigDecimal startingPrice) {
        super(name, startingPrice);
    }
    public Vehicle(String id, String name, BigDecimal startingPrice) {
        super(id, name, startingPrice);
    }
    public String getManufacturer() {
        return manufacturer;
    }
    public void setManufacturer(String manufacturer) {
        this.manufacturer = manufacturer;
    }
    public int getYearMade() {
        return yearMade;
    }
    public void setYearMade(int yearMade) {
        this.yearMade = yearMade;
    }
    
    // [TIEU CHI 2 - OOP] Polymorphism (overriding): Vehicle trả "Vehicle".
    @Override
    public String getCategory() {
        return "Vehicle";
    }
}
