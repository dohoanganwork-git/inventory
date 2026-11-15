package vn.songdem.inventory.config;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;

/**
 * Phiên bản 2 cơ sở đổi cấu trúc CSDL (tồn kho tách theo cơ sở). Nếu CSDL còn cấu trúc của phiên bản 1 cơ sở
 * (cột current_stock nằm trong bảng mat_hang), dừng khởi động và hướng dẫn tạo lại CSDL,
 * tránh để Hibernate cập nhật dở dang làm hỏng dữ liệu.
 */
@Component
public class LegacySchemaGuard implements BeanPostProcessor {

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof DataSource ds) check(ds);
        return bean;
    }

    private static void check(DataSource ds) {
        boolean legacy;
        try (Connection c = ds.getConnection();
             ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, "mat_hang", "current_stock")) {
            legacy = rs.next();
        } catch (Exception e) {
            return; // Không kiểm tra được (CSDL chưa sẵn sàng) – để Spring báo lỗi kết nối như bình thường.
        }
        if (legacy) {
            throw new IllegalStateException("""

                    ================================================================================
                    CSDL đang dùng cấu trúc của phiên bản 1 cơ sở, không tương thích với phiên bản 2 cơ sở.
                    Hãy tạo lại CSDL rồi chạy lại ứng dụng (dữ liệu mẫu sẽ được tạo lại tự động):
                        DROP DATABASE kho_songdem;
                        CREATE DATABASE kho_songdem CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
                    (Thay kho_songdem bằng tên CSDL bạn đang dùng nếu khác.)
                    ================================================================================
                    """);
        }
    }
}
