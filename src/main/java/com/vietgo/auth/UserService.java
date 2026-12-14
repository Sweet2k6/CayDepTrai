package com.vietgo.auth;

import com.vietgo.common.Patterns;
import com.vietgo.domain.Role;
import com.vietgo.domain.User;
import com.vietgo.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.Errors;

import java.util.Optional;

/** Nghiep vu tai khoan: dang ky, cap nhat ho so, doi mat khau. */
@Service
public class UserService {

    private final UserRepository userRepo;
    private final PasswordEncoder encoder;

    public UserService(UserRepository userRepo, PasswordEncoder encoder) {
        this.userRepo = userRepo;
        this.encoder = encoder;
    }

    public Optional<User> findByEmail(String email) {
        return email == null ? Optional.empty() : userRepo.findByEmailIgnoreCase(email.trim());
    }

    /** Kiem tra nghiep vu bo sung cho form dang ky (sau Bean Validation). */
    public void validateRegistration(RegisterForm form, Errors errors) {
        if (form.getEmail() != null && userRepo.existsByEmailIgnoreCase(form.getEmail().trim())) {
            errors.rejectValue("email", "duplicate", "Email này đã được đăng ký");
        }
        String phone = Patterns.normalizePhone(form.getPhone());
        if (phone != null && !phone.isBlank() && userRepo.existsByPhone(phone)) {
            errors.rejectValue("phone", "duplicate", "Số điện thoại này đã được đăng ký");
        }
        if (form.getPassword() != null && !form.getPassword().equals(form.getConfirmPassword())) {
            errors.rejectValue("confirmPassword", "mismatch", "Mật khẩu nhập lại không khớp");
        }
    }

    @Transactional
    public User register(RegisterForm form) {
        User u = new User();
        u.setFullName(Patterns.normalizeName(form.getFullName()));
        u.setEmail(form.getEmail().trim().toLowerCase());
        u.setPhone(Patterns.normalizePhone(form.getPhone()));
        u.setPasswordHash(encoder.encode(form.getPassword()));
        u.setRole(Role.USER);
        return userRepo.save(u);
    }

    @Transactional
    public void updateProfile(User user, ProfileForm form, Errors errors) {
        String phone = Patterns.normalizePhone(form.getPhone());
        if (userRepo.existsByPhoneAndIdNot(phone, user.getId())) {
            errors.rejectValue("phone", "duplicate", "Số điện thoại đã được tài khoản khác sử dụng");
            return;
        }
        User u = userRepo.findById(user.getId()).orElseThrow();
        u.setFullName(Patterns.normalizeName(form.getFullName()));
        u.setPhone(phone);
    }

    @Transactional
    public void changePassword(User user, ChangePasswordForm form, Errors errors) {
        User u = userRepo.findById(user.getId()).orElseThrow();
        if (!encoder.matches(form.getCurrentPassword(), u.getPasswordHash())) {
            errors.rejectValue("currentPassword", "wrong", "Mật khẩu hiện tại không đúng");
            return;
        }
        if (!form.getNewPassword().equals(form.getConfirmPassword())) {
            errors.rejectValue("confirmPassword", "mismatch", "Mật khẩu nhập lại không khớp");
            return;
        }
        if (encoder.matches(form.getNewPassword(), u.getPasswordHash())) {
            errors.rejectValue("newPassword", "same", "Mật khẩu mới phải khác mật khẩu hiện tại");
            return;
        }
        u.setPasswordHash(encoder.encode(form.getNewPassword()));
    }

    /** Quan tri tao tai khoan nhan vien (vai tro STAFF). */
    @Transactional(rollbackFor = Exception.class)
    public User createStaff(com.vietgo.admin.StaffForm form, Errors errors) {
        if (form.getEmail() != null && userRepo.existsByEmailIgnoreCase(form.getEmail().trim())) {
            errors.rejectValue("email", "duplicate", "Email này đã được sử dụng");
        }
        String phone = Patterns.normalizePhone(form.getPhone());
        if (phone != null && userRepo.existsByPhone(phone)) {
            errors.rejectValue("phone", "duplicate", "Số điện thoại này đã được sử dụng");
        }
        if (errors.hasErrors()) return null;
        User u = new User();
        u.setFullName(Patterns.normalizeName(form.getFullName()));
        u.setEmail(form.getEmail().trim().toLowerCase());
        u.setPhone(phone);
        u.setPasswordHash(encoder.encode(form.getPassword()));
        u.setRole(Role.STAFF);
        return userRepo.save(u);
    }

    /**
     * Doi vai tro Khach hang <-> Nhan vien. Khong cho doi vai tro cua chinh minh
     * va cua tai khoan quan tri khac (tranh tu khoa quyen / chiem quyen).
     */
    @Transactional(rollbackFor = Exception.class)
    public User changeRole(Long userId, Role role, User admin) {
        User u = userRepo.findById(userId).orElseThrow();
        if (u.getId().equals(admin.getId())) {
            throw new com.vietgo.common.BusinessException("Không thể tự đổi vai trò của chính bạn.");
        }
        if (u.getRole() == Role.ADMIN) {
            throw new com.vietgo.common.BusinessException("Không thể đổi vai trò của tài khoản quản trị.");
        }
        if (role != Role.USER && role != Role.STAFF) {
            throw new com.vietgo.common.BusinessException("Chỉ được chuyển giữa Khách hàng và Nhân viên.");
        }
        u.setRole(role);
        return u;
    }

    /**
     * Cap mat khau tam khi khach quen mat khau (khach goi hotline, quan tri vien xac minh SĐT/email roi cap lai).
     * Khong dat lai mat khau cua chinh minh (doi trong Tai khoan) va cua quan tri vien khac.
     * Tra ve mat khau tam de doc cho khach mot lan; CSDL chi luu ban bam BCrypt.
     */
    @Transactional(rollbackFor = Exception.class)
    public String resetPassword(Long userId, User admin) {
        User u = userRepo.findById(userId).orElseThrow();
        if (u.getId().equals(admin.getId())) {
            throw new com.vietgo.common.BusinessException("Hãy đổi mật khẩu của chính bạn trong mục Tài khoản.");
        }
        if (u.getRole() == Role.ADMIN) {
            throw new com.vietgo.common.BusinessException("Không thể đặt lại mật khẩu của tài khoản quản trị khác.");
        }
        String temp = tempPassword();
        u.setPasswordHash(encoder.encode(temp));
        return temp;
    }

    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    /** 10 ky tu, du chu hoa, chu thuong, chu so (khop quy tac mat khau manh); bo cac ky tu de nham O/0, l/1. */
    static String tempPassword() {
        String upper = "ABCDEFGHJKLMNPQRSTUVWXYZ", lower = "abcdefghijkmnpqrstuvwxyz", digit = "23456789";
        String all = upper + lower + digit;
        char[] c = new char[10];
        c[0] = upper.charAt(RANDOM.nextInt(upper.length()));
        c[1] = lower.charAt(RANDOM.nextInt(lower.length()));
        c[2] = digit.charAt(RANDOM.nextInt(digit.length()));
        for (int i = 3; i < c.length; i++) c[i] = all.charAt(RANDOM.nextInt(all.length()));
        for (int i = c.length - 1; i > 0; i--) { int j = RANDOM.nextInt(i + 1); char t = c[i]; c[i] = c[j]; c[j] = t; }
        return new String(c);
    }

    @Transactional
    public void toggleEnabled(Long userId, User admin) {
        User u = userRepo.findById(userId).orElseThrow();
        if (u.getId().equals(admin.getId())) {
            throw new com.vietgo.common.BusinessException("Không thể tự khóa tài khoản của chính bạn.");
        }
        u.setEnabled(!u.isEnabled());
    }
}
