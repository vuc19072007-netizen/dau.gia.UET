package model.item;
import java.math.BigDecimal;
// [TIEU CHI 1 - Thiết kế lớp & cây kế thừa] Art kế thừa Item.
public class Art extends Item {
    private String artist;
    private int yearPublished;
    // Constructor tạo Art mới (id tự sinh trong Entity). Ai gọi: ArtFactory.createItem, ServerLauncher (dữ liệu mẫu).
    public Art(String name, BigDecimal startingPrice) {
        super(name, startingPrice);
    }
    // Constructor với id cho sẵn. Ai gọi: ArtFactory.createItemById.
    public Art(String id, String name, BigDecimal startingPrice) {
        super(id, name, startingPrice);
    }
    // getArtist() - trả về tên họa sĩ.
    public String getArtist() {
        return artist;
    }
    // setArtist() - gán tên họa sĩ.
    public void setArtist(String artist) {
        this.artist = artist;
    }
    // getYearPublished() - trả về năm sáng tác.
    public int getYearPublished() {
        return yearPublished;
    }
    // setYearPublished() - gán năm sáng tác.
    public void setYearPublished(int yearPublished) {
        this.yearPublished = yearPublished;
    }
    
    // [TIEU CHI 2 - OOP] Polymorphism (overriding): Art trả "Art".
    @Override
    public String getCategory() {
        return "Art";
    }
}
