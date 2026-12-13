package kr.seheon.joobjoob.codegen;

import java.nio.file.Path;
import org.flywaydb.core.Flyway;
import org.jooq.codegen.GenerationTool;
import org.jooq.meta.jaxb.Configuration;
import org.jooq.meta.jaxb.Database;
import org.jooq.meta.jaxb.Generate;
import org.jooq.meta.jaxb.Generator;
import org.jooq.meta.jaxb.Jdbc;
import org.jooq.meta.jaxb.Target;
import org.testcontainers.postgresql.PostgreSQLContainer;

public final class GenerateSchema {

	private GenerateSchema() {
	}

	public static void main(String[] args) throws Exception {
		String image = args[0];
		Path migrations = Path.of(args[1]);
		String outputDirectory = args[2];
		try (var postgres = new PostgreSQLContainer(image)) {
			postgres.start();
			Flyway.configure()
				.dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
				.locations("filesystem:" + migrations)
				.load()
				.migrate();

			GenerationTool.generate(new Configuration()
				.withJdbc(new Jdbc().withUrl(postgres.getJdbcUrl()).withUser(postgres.getUsername())
					.withPassword(postgres.getPassword()))
				.withGenerator(new Generator()
					.withDatabase(new Database().withName("org.jooq.meta.postgres.PostgresDatabase")
						.withInputSchema("public").withExcludes("flyway_schema_history")
						.withOutputSchemaToDefault(true))
					.withGenerate(new Generate().withGeneratedAnnotation(true).withGeneratedAnnotationDate(false)
						.withGeneratedAnnotationConfigurationHash(false).withNewline("\n"))
					.withTarget(new Target().withDirectory(outputDirectory).withPackageName("kr.seheon.joobjoob.db")
						.withEncoding("UTF-8").withLocale("en").withClean(true))));
		}
	}
}
