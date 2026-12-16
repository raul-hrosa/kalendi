package com.rhrosa.automation.faq;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.common.web.JsonFields;
import com.rhrosa.automation.engine.FaqItem;
import com.rhrosa.automation.engine.FaqModule;
import com.rhrosa.automation.engine.ServiceInfo;
import com.rhrosa.automation.services.ServiceOffering;
import com.rhrosa.automation.services.ServiceRepository;
import com.rhrosa.automation.tenant.BusinessHoursJson;
import com.rhrosa.automation.tenant.TenantSettingsRepository;

import tools.jackson.databind.JsonNode;

/** Perguntas frequentes (spec 5.8 e 7.7). */
@Service
public class FaqService {

	/** Campos que uma resposta automática aceita mudar (o texto é gerado). */
	private static final Set<String> AUTO_EDITABLE = Set.of("active", "sortOrder", "keywords");

	private final FaqRepository faq;
	private final ServiceRepository services;
	private final TenantSettingsRepository settings;
	private final AuditService audit;

	FaqService(FaqRepository faq, ServiceRepository services, TenantSettingsRepository settings, AuditService audit) {
		this.faq = faq;
		this.services = services;
		this.settings = settings;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	public List<FaqView> list() {
		List<FaqEntry> rows = faq.findAllByOrderBySortOrderAscTitleAsc();
		Answers answers = answers(rows);
		return rows.stream().map(r -> FaqView.of(r, answers.of(r))).toList();
	}

	@Transactional
	public FaqView create(CreateFaqRequest body) {
		int sortOrder = body.sortOrder() != null ? body.sortOrder() : nextSortOrder();
		FaqEntry row = faq.saveAndFlush(new FaqEntry(body.title(), body.answer(), body.keywords(),
				FaqItem.Source.MANUAL, body.active(), sortOrder));
		return FaqView.of(row, row.getAnswer());
	}

	@Transactional
	public FaqView update(UUID id, JsonNode body) {
		FaqEntry row = faq.findById(id).orElseThrow(() -> IdPath.notFound("Pergunta"));
		FieldErrors errors = new FieldErrors();
		JsonFields in = new JsonFields(body, errors);
		if (!body.isObject() || body.isEmpty()) {
			throw errors.add("", "Informe ao menos um campo").throwNow();
		}
		List<String> given = new ArrayList<>();
		for (String field : List.of("title", "answer", "keywords", "active", "sortOrder")) {
			if (in.has(field)) {
				given.add(field);
			}
		}
		if (row.getSource() != FaqItem.Source.MANUAL) {
			List<String> blocked = given.stream().filter(k -> !AUTO_EDITABLE.contains(k)).toList();
			if (!blocked.isEmpty()) {
				FieldErrors auto = new FieldErrors();
				blocked.forEach(path -> auto.add(path, "Campo gerado automaticamente"));
				throw new AppException(ErrorCode.VALIDATION_FAILED,
						"Respostas automáticas só podem ser ativadas, desativadas, reordenadas ou ter as palavras-chave editadas",
						HttpStatus.BAD_REQUEST, auto.details());
			}
		}
		if (in.has("title")) {
			String title = in.text("title", 1, 24, "Informe o título");
			if (title != null) {
				row.setTitle(title);
			}
		}
		if (in.has("answer")) {
			String answer = in.text("answer", 1, 1024, "Informe a resposta");
			if (answer != null) {
				row.setAnswer(answer);
			}
		}
		if (in.has("keywords")) {
			List<String> keywords = keywords(in.get("keywords"), errors);
			if (keywords != null) {
				row.setKeywords(keywords);
			}
		}
		if (in.has("active")) {
			Boolean active = in.bool("active");
			if (active != null) {
				row.setActive(active);
			}
		}
		if (in.has("sortOrder")) {
			Integer order = in.integer("sortOrder", 0, 10_000, "Use de 0 a 10000");
			if (order != null) {
				row.setSortOrder(order);
			}
		}
		errors.throwIfAny();
		faq.saveAndFlush(row);
		return FaqView.of(row, answers(List.of(row)).of(row));
	}

	@Transactional
	public Map<String, Boolean> remove(AuthInfo auth, UUID id) {
		FaqEntry row = faq.findById(id).orElseThrow(() -> IdPath.notFound("Pergunta"));
		if (row.getSource() != FaqItem.Source.MANUAL) {
			throw new AppException(ErrorCode.CONFLICT, "Respostas automáticas não podem ser removidas; desative-a",
					HttpStatus.CONFLICT, null);
		}
		faq.delete(row);
		audit.record(AuditEntry.of("faq.deleted", auth.userId(), auth.tenantId(), null)
				.withMetadata(Map.of("faqId", id.toString(), "title", row.getTitle())));
		return Map.of("ok", true);
	}

	private static List<String> keywords(JsonNode node, FieldErrors errors) {
		if (node == null || !node.isArray() || node.size() > 30) {
			errors.add("keywords", "Use até 30 palavras-chave");
			return null;
		}
		List<String> out = new ArrayList<>();
		for (JsonNode k : node) {
			String value = k.isString() ? k.asString().trim() : "";
			if (value.isEmpty() || value.length() > 50) {
				errors.add("keywords", "Cada palavra-chave tem de 1 a 50 caracteres");
				return null;
			}
			out.add(value);
		}
		return out;
	}

	private int nextSortOrder() {
		Integer max = faq.maxSortOrder();
		return max == null ? 0 : max + 1;
	}

	/** Nas automáticas, mostra o texto que o bot envia hoje (o banco guarda só um marcador). */
	private Answers answers(List<FaqEntry> rows) {
		boolean needServices = rows.stream().anyMatch(r -> r.getSource() == FaqItem.Source.AUTO_SERVICES);
		boolean needHours = rows.stream().anyMatch(r -> r.getSource() == FaqItem.Source.AUTO_HOURS);
		String servicesText = needServices ? FaqModule.servicesAnswer(services.findAllByActiveTrueOrderBySortOrderAscNameAsc()
				.stream().map(FaqService::info).toList()) : "";
		String hoursText = needHours ? FaqModule.hoursAnswer(BusinessHoursJson.fromStored(
				settings.findById(TenantContext.required()).orElseThrow().getBusinessHours())) : "";
		return new Answers(servicesText, hoursText);
	}

	private record Answers(String services, String hours) {
		String of(FaqEntry r) {
			return switch (r.getSource()) {
				case AUTO_SERVICES -> services;
				case AUTO_HOURS -> hours;
				case MANUAL -> r.getAnswer();
			};
		}
	}

	static ServiceInfo info(ServiceOffering s) {
		return new ServiceInfo(s.getId().toString(), s.getName(), s.getDescription(), s.getDurationMinutes(),
				s.getPrice());
	}
}
