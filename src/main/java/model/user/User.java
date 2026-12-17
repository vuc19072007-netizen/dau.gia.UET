package model.user;
import model.Entity;

/*
 * User - LỚP TRỪU TƯỢNG cho mọi tài khoản. Lớp con: Bidder, Seller, Admin.
 * Kế thừa Entity (có id, thời gian tạo/sửa) và thêm thông tin đăng nhập.
 * Đóng gói: mọi trường private, chỉ đọc/ghi qua getter/setter có kiểm tra dữ liệu.
 */
// [TIEU CHI 1 - Thiết kế lớp & cây kế thừa] User kế thừa Entity; là lớp cha của Bidder, Seller, Admin.
// [TIEU CHI 2 - OOP] Inheritance + Abstraction: lớp trừu tượng, phần chung của mọi tài khoản viết một lần ở đây.
public abstract class User extends Entity{
    // [TIEU CHI 2 - OOP] Encapsulation: mọi trường private; setter có kiểm tra dữ liệu (validate...).
    private String name;
    private String phoneNumber;   // dùng làm tên đăng nhập, phải duy nhất
    private String password;
    private String address;
    private boolean isActive=true; // false = bị admin khóa
    private String role;           // "BIDDER" / "SELLER" / "ADMIN"
    //khong truyen id
    // Constructor 1: Entity tự sinh id mới (đăng ký tài khoản mới).
    public User(String name,String phoneNumber,String password,String address,String role){
        super();
        initializeUser(name,phoneNumber,password,address,role);
    }
    //truyen id
    // Constructor 2 (OVERLOAD): dùng id có sẵn.
    // [TIEU CHI 2 - OOP] Polymorphism (overloading): 2 constructor cùng tên, khác tham số.
    public User(String id,String name,String phoneNumber,String password,String address,String role){
        super(id);
        initializeUser(name,phoneNumber,password,address,role);
    }
    // initializeUser() - phần chung của 2 constructor: kiểm tra rồi gán từng trường.
    // Dữ liệu sai thì ném IllegalArgumentException -> tài khoản không được tạo.
    private void initializeUser(String name,String phoneNumber,String password,String address,String role){
        validatePhoneNumber(phoneNumber);
        validatePassword(password);
        this.name = validateName(name);
        this.phoneNumber=phoneNumber;
        this.password=password;
        this.address=address;
        this.role=validateRole(role);

    }
    //hàm số điện thoại phải 10 số
    // "\\d{10}" là biểu thức chính quy: đúng 10 chữ số, không ký tự khác.
    private void validatePhoneNumber(String phone){
        if(phone==null|| !phone.matches("\\d{10}")){
            throw new IllegalArgumentException("Số điện thoại phải gồm 10 chữ số");
        }
    }
    // hàm kiểm tra mật khẩu phải từ 8 đến 15 ký tự
    private void validatePassword(String pass){
        if(pass==null||pass.length()<8||pass.length()>15){
            throw new IllegalArgumentException("Mật khẩu phải có 8 đến 15 ký tự");
        }
    }
    // hàm kiểm tra tên không được để trống
    // Trả về: tên đã bỏ khoảng trắng hai đầu.
    private String validateName(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Tên không được để trống");
        }
        return name.trim();
    }
    // hàm kiểm tra vai trò phải là BIDDER, SELLER hoặc ADMIN
    // Trả về: chính role nếu hợp lệ.
    private String validateRole(String role) {
        if (role == null) {
            throw new IllegalArgumentException("Vai trò không được null");
        }
        if (!role.equals("BIDDER")
                && !role.equals("SELLER")
                && !role.equals("ADMIN")) {
            throw new IllegalArgumentException(
                "Vai trò phải là BIDDER, SELLER hoặc ADMIN");
        }
        return role;
    }
    /*
     * name, password, address có thể bị đổi (setter) trong lúc luồng khác đang đọc
     * (getter), ví dụ một client đổi mật khẩu khi client khác đang đăng nhập.
     * synchronized trên cả getter và setter để luồng đọc luôn thấy giá trị mới nhất
     * và không đọc giữa chừng lúc đang ghi. Cùng cách với isActive()/setActive().
     * phoneNumber và role không có setter (không đổi sau khi tạo) nên không cần.
     */
    // Trả về: tên hiển thị.
    public synchronized String getName(){
        return name;
    }
    // Trả về: số điện thoại (tên đăng nhập).
    public String getPhoneNumber(){
        return phoneNumber;
    }
    // Trả về: mật khẩu (AuctionManager.login dùng để so khớp).
    public synchronized String getPassword(){
        return password;
    }
    // Trả về: địa chỉ.
    public synchronized String getAddress(){
        return address;
    }
    // Trả về: vai trò "BIDDER"/"SELLER"/"ADMIN".
    public String getRole(){
        return role;
    }
    // Trả về: true nếu tài khoản đang hoạt động, false nếu bị khóa.
    public synchronized boolean isActive(){
        return isActive;
    }
    // Đổi mật khẩu (có kiểm tra 8-15 ký tự).
    public synchronized void setPassword(String newPassword){
        validatePassword(newPassword);
        this.password=newPassword;
        markUpdated();
    }
    // Khóa (false) / mở khóa (true) tài khoản - Admin dùng.
    public synchronized void setActive(boolean active){
        this.isActive=active;
        markUpdated();
    }
    // Đổi tên (không được rỗng).
    public synchronized void setName(String name) {
        this.name = validateName(name);
        markUpdated();
    }

    // Đổi địa chỉ.
    public synchronized void setAddress(String address) {
        this.address = address;
        markUpdated();
    }
}
