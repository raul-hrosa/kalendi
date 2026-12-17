package com.rhrosa.automation.catalog;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

/** Plano de assinatura (catálogo global, cadastrado pelo console). Mudar o preço só vale para novas contratações. */
@Entity
@Table(name = "plans")
public class Plan {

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
	@CollectionTable(name = "plan_addons", joinColumns = @JoinColumn(name = "plan_key"))
	@Column(name = "addon_key")
	private Set<String> addonKeys = new LinkedHashSet<>();

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "plan_features", joinColumns = @JoinColumn(name = "plan_key"))
	private List<FeatureGrant> features = new ArrayList<>();

	protected Plan() {
	}

	public Plan(String key, String name, String description, int monthlyPriceCents, boolean active, int sortOrder) {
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
	public Set<String> getAddonKeys() { return addonKeys; }
	public List<FeatureGrant> getFeatures() { return features; }

	/** Cota do recurso neste plano, ou 0 quando o plano não o libera. */
	public int quotaOf(Feature feature) {
		return features.stream().filter(g -> g.getFeatureKey().equals(feature.name()) && g.getQuota() != null)
				.mapToInt(FeatureGrant::getQuota).sum();
	}

	public void edit(String name, String description, int monthlyPriceCents, boolean active, int sortOrder) {
		this.name = name;
		this.description = description;
		this.monthlyPriceCents = monthlyPriceCents;
		this.active = active;
		this.sortOrder = sortOrder;
	}

	public void replaceAddons(Set<String> keys) {
		addonKeys.clear();
		addonKeys.addAll(keys);
	}

	public void replaceFeatures(List<FeatureGrant> grants) {
		features.clear();
		features.addAll(grants);
	}
}
