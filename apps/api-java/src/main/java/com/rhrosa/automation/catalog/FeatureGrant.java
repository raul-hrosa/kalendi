package com.rhrosa.automation.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Um recurso liberado por um plano ou complemento; {@code quota} nula quando o recurso só liga ou desliga. */
@Embeddable
public class FeatureGrant {

	@Column(name = "feature_key", nullable = false)
	private String featureKey;

	@Column(name = "quota")
	private Integer quota;

	protected FeatureGrant() {
	}

	public FeatureGrant(String featureKey, Integer quota) {
		this.featureKey = featureKey;
		this.quota = quota;
	}

	public String getFeatureKey() { return featureKey; }
	public Integer getQuota() { return quota; }
}
