package com.rhrosa.automation.catalog;

import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

/** Complemento que se soma à mensalidade de um plano que o aceita (catálogo global). */
@Entity
@Table(name = "addons")
public class Addon {

	@Id
	@Column(name = "key")
	private String key;

	@Column(nullable = false)
	private String name;

	private String description;

	@Column(name = "monthly_price_cents", nullable = false)
	private int monthlyPriceCents;

	@Column(nullable = false)
	private boolean active;

	@Column(name = "sort_order", nullable = false)
	private int sortOrder;

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "addon_features", joinColumns = @JoinColumn(name = "addon_key"))
	private List<FeatureGrant> features = new ArrayList<>();

	protected Addon() {
	}

	public Addon(String key, String name, String description, int monthlyPriceCents, boolean active, int sortOrder) {
		this.key = key;
		this.name = name;
		this.description = description;
		this.monthlyPriceCents = monthlyPriceCents;
		this.active = active;
		this.sortOrder = sortOrder;
	}

	public String getKey() { return key; }
	public String getName() { return name; }
	public String getDescription() { return description; }
	public int getMonthlyPriceCents() { return monthlyPriceCents; }
	public boolean isActive() { return active; }
	public int getSortOrder() { return sortOrder; }
	public List<FeatureGrant> getFeatures() { return features; }

	public void edit(String name, String description, int monthlyPriceCents, boolean active, int sortOrder) {
		this.name = name;
		this.description = description;
		this.monthlyPriceCents = monthlyPriceCents;
		this.active = active;
		this.sortOrder = sortOrder;
	}

	public void replaceFeatures(List<FeatureGrant> grants) {
		features.clear();
		features.addAll(grants);
	}
}
