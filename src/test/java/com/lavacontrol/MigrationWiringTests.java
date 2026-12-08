package com.lavacontrol;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class MigrationWiringTests {

	@Autowired
	private JdbcClient jdbcClient;

	@Test
	void flywayHistoryTableExists() {
		Integer tables = jdbcClient.sql(
				"SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'flyway_schema_history'")
			.query(Integer.class)
			.single();

		assertThat(tables).isEqualTo(1);
	}

}
