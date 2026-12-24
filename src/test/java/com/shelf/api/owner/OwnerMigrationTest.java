package com.shelf.api.owner;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.DriverManager;
import static org.assertj.core.api.Assertions.assertThat;

class OwnerMigrationTest {
    @Test
    void ownerMigrationUpgradesAnExistingVersion39Database() throws Exception {
        try (var postgres = new PostgreSQLContainer("postgres:17-alpine")) {
            postgres.start();
            var prior = Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                    .target("39").load();
            prior.migrate();
            assertThat(prior.info().current().getVersion().getVersion()).isEqualTo("39");
            var current = Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()).load();
            assertThat(current.migrate().migrationsExecuted).isEqualTo(1);
            current.validate();
            assertThat(current.info().current().getVersion().getVersion()).isEqualTo("40");
            try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                 var statement = connection.createStatement();
                 var row = statement.executeQuery("""
                         select exists(select 1 from information_schema.columns
                             where table_schema='accounts' and table_name='member' and column_name='disabled_at'),
                             exists(select 1 from information_schema.columns
                             where table_schema='accounts' and table_name='member' and column_name='suspended_until'),
                             to_regclass('accounts.removed_identity') is not null,
                             to_regclass('accounts.owner_audit') is not null
                         """)) {
                assertThat(row.next()).isTrue();
                for (int i=1; i<=4; i++) assertThat(row.getBoolean(i)).isTrue();
            }
        }
    }
}
