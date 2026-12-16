package com.rhrosa.automation.faq;

import java.util.List;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TenantId;
import org.hibernate.type.SqlTypes;

import com.rhrosa.automation.common.persistence.AuditedEntity;
import com.rhrosa.automation.engine.FaqItem;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Pergunta frequente (spec 3.17). Nas automáticas, a resposta é gerada na hora. */
@Entity
@Table(name = "faq_entries")
public class FaqEntry extends AuditedEntity {

	@Id
	@GeneratedValue
	private UUID id;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(nullable = false, length = 24)
	private String title;

	@Column(nullable = false, length = 1024)
	private String answer;

	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(nullable = false, columnDefinition = "text[]")
	private List<String> keywords;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"FaqSource\"")
	private FaqItem.Source source = FaqItem.Source.MANUAL;

	@Column(nullable = false)
	private boolean active = true;

	@Column(name = "sort_order", nullable = false)
	private int sortOrder;

	protected FaqEntry() {
	}

	public FaqEntry(String title, String answer, List<String> keywords, FaqItem.Source source, boolean active,
			int sortOrder) {
		this.title = title;
		this.answer = answer;
		this.keywords = keywords;
		this.source = source;
		this.active = active;
		this.sortOrder = sortOrder;
	}

	public UUID getId() { return id; }
	public String getTitle() { return title; }
	public String getAnswer() { return answer; }
	public List<String> getKeywords() { return keywords; }
	public FaqItem.Source getSource() { return source; }
	public boolean isActive() { return active; }
	public int getSortOrder() { return sortOrder; }

	public void setTitle(String title) { this.title = title; }
	public void setAnswer(String answer) { this.answer = answer; }
	public void setKeywords(List<String> keywords) { this.keywords = keywords; }
	public void setActive(boolean active) { this.active = active; }
	public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
}
