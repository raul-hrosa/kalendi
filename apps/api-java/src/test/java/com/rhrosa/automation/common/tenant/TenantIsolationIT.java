package com.rhrosa.automation.common.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.contacts.Contact;
import com.rhrosa.automation.contacts.ContactRepository;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;

@Import(TenantIsolationIT.TestRoutes.class)
class TenantIsolationIT extends PostgresIT {

	@RestController
	static class TestRoutes {
		private final ContactRepository contacts;

		TestRoutes(ContactRepository contacts) {
			this.contacts = contacts;
		}

		@GetMapping("/api/v1/_t/visible-contacts")
		long visible() {
			return contacts.count();
		}
	}

	private static final AtomicInteger PHONES = new AtomicInteger();

	@Autowired
	TenantRepository tenants;
	@Autowired
	ContactRepository contacts;
	@Autowired
	MockMvc mvc;
	@Autowired
	PlatformTransactionManager txManager;

	Tenant a;
	Tenant b;
	Contact aAna;
	Contact bBia;

	@BeforeEach
	void twoTenantsWithTwoContactsEach() {
		a = tenants.save(new Tenant("Empresa A", "a-" + UUID.randomUUID()));
		b = tenants.save(new Tenant("Empresa B", "b-" + UUID.randomUUID()));
		aAna = createIn(a, "Ana", "+5511977777777");
		createIn(a, "Ana 2", phone());
		bBia = createIn(b, "Bia", "+5511977777777");
		createIn(b, "Bia 2", phone());
	}

	private Contact createIn(Tenant tenant, String name, String phone) {
		return TenantContext.runAs(tenant.getId(), () -> contacts.save(new Contact(name, phone)));
	}

	private static String phone() {
		return "+55119" + String.format("%08d", PHONES.incrementAndGet());
	}

	@Test
	void findAllReturnsOnlyCurrentTenant() {
		List<Contact> visible = TenantContext.runAs(a.getId(), () -> contacts.findAll());

		assertThat(visible).hasSize(2).allSatisfy(c -> assertThat(c.getTenantId()).isEqualTo(a.getId()));
	}

	@Test
	void findByIdOfOtherTenantIsEmpty() {
		assertThat(TenantContext.runAs(a.getId(), () -> contacts.findById(bBia.getId()))).isEmpty();
		assertThat(TenantContext.runAs(b.getId(), () -> contacts.findById(bBia.getId()))).isPresent();
	}

	@Test
	void customJpqlQueryIsScoped() {
		// O mesmo telefone existe nos dois tenants.
		List<Contact> found = TenantContext.runAs(a.getId(), () -> contacts.findByPhone("+5511977777777"));

		assertThat(found).hasSize(1);
		assertThat(found.get(0).getId()).isEqualTo(aAna.getId());
	}

	@Test
	void countAndExistsAreScoped() {
		assertThat(TenantContext.runAs(a.getId(), () -> contacts.count())).isEqualTo(2);
		assertThat(TenantContext.runAs(a.getId(), () -> contacts.existsById(bBia.getId()))).isFalse();
	}

	@Test
	void saveFillsTenantFromContext() {
		Contact saved = createIn(a, "Nova", phone());

		assertThat(saved.getTenantId()).isEqualTo(a.getId());
	}

	@Test
	void saveWithoutTenantContextFails() {
		assertThatThrownBy(() -> contacts.save(new Contact("Sem empresa", phone())))
				.isInstanceOf(DataAccessException.class);
		assertThat(TenantContext.runAs(a.getId(), () -> contacts.count())).isEqualTo(2);
	}

	@Test
	void deleteByIdOfOtherTenantDeletesNothing() {
		TenantContext.runAs(a.getId(), () -> contacts.deleteById(bBia.getId()));

		assertThat(TenantContext.runAs(b.getId(), () -> contacts.findById(bBia.getId()))).isPresent();
	}

	@Test
	void withoutContextNothingIsVisible() {
		assertThat(contacts.count()).isZero();
		assertThat(contacts.findById(aAna.getId())).isEmpty();
	}

	@Test
	void contextRestoredAfterNestedRunAs() {
		TenantContext.runAs(a.getId(), () -> {
			TenantContext.runAs(b.getId(), () -> assertThat(TenantContext.current()).contains(b.getId()));
			assertThat(TenantContext.current()).contains(a.getId());
		});

		assertThat(TenantContext.current()).isEmpty();
	}

	@Test
	@WithMockUser
	void contextDoesNotLeakBetweenRequests() throws Exception {
		mvc.perform(get("/api/v1/_t/visible-contacts").requestAttr(TenantContextFilter.ATTRIBUTE, a.getId()))
				.andExpect(status().isOk()).andExpect(content().string("2"));

		// Mesma thread, requisição seguinte sem tenant: não pode enxergar nada do anterior.
		assertThat(TenantContext.current()).isEmpty();
		mvc.perform(get("/api/v1/_t/visible-contacts")).andExpect(status().isOk()).andExpect(content().string("0"));
	}

	@Test
	void switchingTenantInsideATransactionIsRejected() {
		var tx = new TransactionTemplate(txManager);

		// A sessão do Hibernate já está presa ao tenant A: trocar para B no meio leria/gravaria em A.
		assertThatThrownBy(() -> TenantContext.runAs(a.getId(), () -> tx.execute(status -> {
			contacts.count();
			return TenantContext.runAs(b.getId(), () -> contacts.count());
		}))).isInstanceOf(IllegalStateException.class).hasMessageContaining("transação");
	}

	@Test
	void openingATenantInsideATransactionWithoutOneIsRejected() {
		var tx = new TransactionTemplate(txManager);

		assertThatThrownBy(() -> tx.execute(status -> TenantContext.runAs(a.getId(), () -> contacts.count())))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void sameTenantInsideATransactionIsAllowed() {
		var tx = new TransactionTemplate(txManager);

		Long count = TenantContext.runAs(a.getId(),
				() -> tx.execute(status -> TenantContext.runAs(a.getId(), () -> contacts.count())));

		assertThat(count).isEqualTo(2);
	}
}
