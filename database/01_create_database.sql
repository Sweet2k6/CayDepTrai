-- =====================================================================
--  VietGo - Tao database tren SQL Server
--  Chay file nay MOT LAN bang SQL Server Management Studio (SSMS)
--  hoac Azure Data Studio truoc khi khoi dong ung dung.
--  Cac bang se do Hibernate tu tao (spring.jpa.hibernate.ddl-auto=update),
--  du lieu mau do DataSeeder tu sinh khi database con trong.
--
--  Yeu cau: SQL Server bat che do "SQL Server and Windows Authentication"
--  (SSMS: chuot phai server -> Properties -> Security), bat TCP/IP cong 1433.
-- =====================================================================
IF DB_ID(N'VietGoDB') IS NULL
BEGIN
    CREATE DATABASE VietGoDB COLLATE Vietnamese_CI_AS;
END
GO

-- Tai khoan dang nhap rieng cho ung dung (khop application.properties)
IF SUSER_ID(N'vietgo_app') IS NULL
BEGIN
    CREATE LOGIN vietgo_app WITH PASSWORD = N'VietGo@2026',
        DEFAULT_DATABASE = VietGoDB, CHECK_POLICY = OFF;
END
GO

USE VietGoDB;
GO

IF USER_ID(N'vietgo_app') IS NULL
BEGIN
    CREATE USER vietgo_app FOR LOGIN vietgo_app;
END
ALTER ROLE db_owner ADD MEMBER vietgo_app;
GO
