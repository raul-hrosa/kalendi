package com.rhrosa.automation.demo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import com.rhrosa.automation.config.AppProperties;

/** Roda o seed e a criação do administrador da plataforma quando o ambiente pede. Sem pedido, não faz nada. */
@Component
class SeedRunner implements ApplicationRunner {

	private static final Logger LOG = LoggerFactory.getLogger(SeedRunner.class);

	private final SeedProperties props;
	private final AppProperties app;
	private final DevSeed seed;

	SeedRunner(SeedProperties props, AppProperties app, DevSeed seed) {
		this.props = props;
		this.app = app;
		this.seed = seed;
	}

	@Override
	public void run(ApplicationArguments args) {
		if (props.enabled()) {
			if (app.production()) {
				throw new IllegalStateException("SEED_ENABLED não vale em produção: criaria contas com senhas de demonstração");
			}
			if (props.adminPassword() == null || props.platformPassword() == null) {
				throw new IllegalStateException("Defina SEED_ADMIN_PASSWORD e SEED_PLATFORM_PASSWORD (veja .env.example)");
			}
			LOG.info("Seed: criadas {}", seed.seed(props.adminPassword(), props.platformPassword()));
		}
		if (props.platformAdminEmail() != null) {
			seed.createPlatformAdmin(props.platformAdminEmail(), props.platformAdminName(), props.platformAdminPassword());
		}
	}
}
