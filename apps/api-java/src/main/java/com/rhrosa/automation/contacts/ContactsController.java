package com.rhrosa.automation.contacts;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.IdPath;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import tools.jackson.databind.JsonNode;

@Tag(name = "contacts")
@RestController
@RequestMapping("/api/v1/contacts")
class ContactsController {

	private static final int SEARCH_MAX = 100;

	private final ContactsService contacts;
	private final ContactErasure erasure;

	ContactsController(ContactsService contacts, ContactErasure erasure) {
		this.contacts = contacts;
		this.erasure = erasure;
	}

	@Operation(summary = "Lista de contatos", description = "Busca por nome, telefone ou e-mail.")
	@GetMapping
	Map<String, Object> list(@RequestParam(required = false) String search,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) String limit) {
		FieldErrors errors = new FieldErrors();
		if (search != null && search.trim().length() > SEARCH_MAX) {
			errors.add("search", "Use no máximo " + SEARCH_MAX + " caracteres");
		}
		UUID after = null;
		if (cursor != null) {
			try {
				after = UUID.fromString(cursor);
			}
			catch (IllegalArgumentException e) {
				errors.add("cursor", "Identificador inválido");
			}
		}
		int size = ContactsService.DEFAULT_PAGE;
		if (limit != null) {
			try {
				size = Integer.parseInt(limit);
				if (size < 1 || size > ContactsService.MAX_PAGE) {
					errors.add("limit", "Use de 1 a " + ContactsService.MAX_PAGE);
				}
			}
			catch (NumberFormatException e) {
				errors.add("limit", "Use um número inteiro");
			}
		}
		errors.throwIfAny();
		return contacts.list(search, after, size);
	}

	@Operation(summary = "Cadastra um paciente",
			description = "Telefone em formato internacional. Telefone já cadastrado na empresa: 409.")
	@PostMapping
	ContactView create(@Valid @RequestBody CreateContactRequest body) {
		return contacts.create(body);
	}

	@Operation(summary = "Detalhe do contato, com conversas e agendamentos")
	@GetMapping("/{id}")
	ContactDetail detail(@PathVariable String id) {
		return contacts.detail(IdPath.parse(id));
	}

	@Operation(summary = "Exporta os dados do paciente (LGPD)",
			description = "Arquivo JSON com cadastro, sessões e atendimentos recorrentes. Paciente anonimizado: 404.")
	@GetMapping("/{id}/export")
	ResponseEntity<PatientExport> export(@PathVariable String id, @AuthenticationPrincipal AuthInfo auth) {
		UUID contact = IdPath.parse(id);
		PatientExport data = contacts.export(contact, auth);
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION,
						ContentDisposition.attachment().filename("paciente-" + contact + ".json").build().toString())
				.body(data);
	}

	@Operation(summary = "Apaga (anonimiza) o paciente (LGPD)",
			description = "Só ADMIN. Irreversível: remove a identidade, cancela as sessões futuras e apaga conversas "
					+ "e links de acesso. O financeiro é mantido. Exige {\"confirm\": true}.")
	@PostMapping("/{id}/erase")
	ContactErasure.Result erase(@PathVariable String id, @RequestBody JsonNode body,
			@AuthenticationPrincipal AuthInfo auth) {
		UUID contact = IdPath.parse(id);
		JsonNode confirm = body == null ? null : body.get("confirm");
		if (confirm == null || !confirm.isBoolean() || !confirm.asBoolean()) {
			throw FieldErrors.failure(java.util.List.of(Map.of("path", "confirm", "message",
					"Confirme com true para apagar o paciente")));
		}
		return erasure.erase(contact, auth);
	}

	@Operation(summary = "Atualiza nome, e-mail, regra de pagamento e valor da sessão do paciente", description = "null apaga o campo.")
	@PatchMapping("/{id}")
	ContactView update(@PathVariable String id, @RequestBody JsonNode body, @AuthenticationPrincipal AuthInfo auth) {
		return contacts.update(IdPath.parse(id), body, auth);
	}
}
