package com.vietgo.domain;

/**
 * Vai tro nguoi dung (RBAC).
 * - USER  : khach hang, chi xem / dat / huy ve cua chinh minh.
 * - STAFF : nhan vien quay ve / cham soc khach hang: tra cuu don, soat ve, xu ly lich tu van,
 *           xem cau hoi chatbot. Khong duoc sua chuyen, khong xem doanh thu, khong quan ly tai khoan.
 * - ADMIN : quan tri he thong, toan quyen.
 */
public enum Role {
    USER("Khách hàng"),
    STAFF("Nhân viên"),
    ADMIN("Quản trị viên");

    private final String label;

    Role(String label) { this.label = label; }

    public String getLabel() { return label; }
}
