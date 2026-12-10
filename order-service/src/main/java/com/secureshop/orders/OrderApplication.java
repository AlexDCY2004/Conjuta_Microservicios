package com.secureshop.orders;

import java.util.Objects;

import org.flywaydb.core.Flyway;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class OrderApplication {
    public static void main(String[] args) {
        if (args.length == 1 && "--migrate-only".equals(args[0])) {
            Flyway.configure()
                    .dataSource(requiredEnv("ORDER_DB_URL"), "orders_migrator", requiredEnv("ORDER_DB_MIGRATOR_PASSWORD"))
                    .locations("classpath:db/migration", "classpath:db/mysql", "classpath:db/compose")
                    .load()
                    .migrate();
            return;
        }
        SpringApplication.run(OrderApplication.class, args);
    }

    private static String requiredEnv(String key) {
        return Objects.requireNonNull(System.getenv(key), "Falta la variable " + key);
    }
}
