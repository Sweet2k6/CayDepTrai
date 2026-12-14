package com.vietgo.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * Nang cap CSDL SQL Server da tao tu phien ban cu.
 *
 * Hibernate 6 tao rang buoc CHECK cho cot enum, vd: CHECK (role IN ('ADMIN','USER')).
 * Che do ddl-auto=update khong sua rang buoc cu, nen khi them vai tro STAFF (nhan vien)
 * cau lenh INSERT se bi SQL Server tu choi. Lop nay xoa rang buoc CHECK cu cua cac cot enum
 * da duoc mo rong; tinh hop le cua gia tri van do enum Java dam bao.
 * Chi chay voi SQL Server, H2 (profile thu nghiem) tao lai bang moi lan nen khong can.
 */
@Component
public class SchemaPatcher {

    private static final Logger log = LoggerFactory.getLogger(SchemaPatcher.class);

    /** Cac cot enum da them gia tri moi so voi ban cu: bang -> cot. */
    private static final String[][] ENUM_COLUMNS = {{"app_users", "role"}};

    private final DataSource dataSource;

    public SchemaPatcher(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public void patch() {
        try (Connection c = dataSource.getConnection()) {
            String product = c.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("sql server")) return;
        } catch (Exception e) {
            log.warn("Khong xac dinh duoc loai CSDL: {}", e.getMessage());
            return;
        }
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        for (String[] tc : ENUM_COLUMNS) {
            String sql = """
                    DECLARE @sql NVARCHAR(MAX) = N'';
                    SELECT @sql = @sql + N'ALTER TABLE ' + QUOTENAME(OBJECT_SCHEMA_NAME(cc.parent_object_id)) + N'.'
                           + QUOTENAME(OBJECT_NAME(cc.parent_object_id)) + N' DROP CONSTRAINT ' + QUOTENAME(cc.name) + N';'
                    FROM sys.check_constraints cc
                    JOIN sys.columns col ON col.object_id = cc.parent_object_id AND col.column_id = cc.parent_column_id
                    WHERE OBJECT_NAME(cc.parent_object_id) = ? AND col.name = ?;
                    IF LEN(@sql) > 0 EXEC sp_executesql @sql;
                    """;
            try {
                jdbc.update(sql, tc[0], tc[1]);
                log.info("Da kiem tra rang buoc CHECK cua {}.{}", tc[0], tc[1]);
            } catch (Exception e) {
                log.warn("Khong the cap nhat rang buoc {}.{}: {}", tc[0], tc[1], e.getMessage());
            }
        }
    }
}
