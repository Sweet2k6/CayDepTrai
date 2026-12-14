-- Mot so truy van kiem tra nhanh khi demo
USE VietGoDB;
GO
-- Don dat ve moi nhat va trang thai
SELECT TOP 20 code, ticket_type, status, contact_name, passenger_count, total_amount, refund_amount, created_at
FROM bookings ORDER BY created_at DESC;

-- Doanh thu rong theo loai ve
SELECT ticket_type, COUNT(*) AS so_don, SUM(total_amount - refund_amount) AS doanh_thu_rong
FROM bookings WHERE paid_at IS NOT NULL GROUP BY ticket_type;

-- Ghe dang bi khoa (giu cho / da ban) theo chuyen
SELECT ticket_type, trip_id, COUNT(*) AS so_ghe FROM seat_locks GROUP BY ticket_type, trip_id ORDER BY so_ghe DESC;

-- Lich tu van sap toi
SELECT appointment_time, full_name, phone, ticket_type, channel, topic, status
FROM consultations WHERE appointment_time >= SYSDATETIME() ORDER BY appointment_time;
GO

-- Lich su giao dich thanh toan / hoan tien (doi soat)
SELECT TOP 30 t.txn_code, b.code AS ma_don, t.txn_type, t.payment_method, t.amount, t.performed_by, t.created_at
FROM payment_transactions t JOIN bookings b ON b.id = t.booking_id
ORDER BY t.created_at DESC;

-- Ve da soat hom nay (nhan vien soat ve)
SELECT code, ticket_type, passenger_count, checked_in_at, checked_in_by
FROM bookings WHERE checked_in_at >= CAST(GETDATE() AS date) ORDER BY checked_in_at DESC;

-- Tai khoan theo vai tro
SELECT role, COUNT(*) AS so_tai_khoan FROM app_users GROUP BY role;

-- Cau hoi chatbot chua hieu (de bo sung kho tri thuc)
SELECT TOP 50 created_at, question, intent FROM chat_logs WHERE matched = 0 ORDER BY created_at DESC;
