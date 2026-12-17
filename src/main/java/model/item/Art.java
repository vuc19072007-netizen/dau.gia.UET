package model.item;
import java.math.BigDecimal;
// [TIEU CHI 1 - Thiết kế lớp & cây kế thừa] Art kế thừa Item.
public class Art extends Item {
    private String artist;
    private int yearPublished;
    public Art(String name, BigDecimal startingPrice) {
        super(name, startingPrice);
    }
    public Art(String id, String name, BigDecimal startingPrice) {
        super(id, name, startingPrice);
    }
    public String getArtist() {
        return artist;
    }
    public void setArtist(String artist) {
        this.artist = artist;
    }
    public int getYearPublished() {
        return yearPublished;
    }
    public void setYearPublished(int yearPublished) {
        this.yearPublished = yearPublished;
    }
    
    // [TIEU CHI 2 - OOP] Polymorphism (overriding): Art trả "Art".
    @Override
    public String getCategory() {
        return "Art";
    }
}
