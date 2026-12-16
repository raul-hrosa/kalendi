package com.rhrosa.automation.archfixtures;

import jakarta.persistence.EntityManager;

/** Fixture: viola "só common usa EntityManager". Não é bean. */
public class BadEntityManagerUser {

	private final EntityManager em;

	public BadEntityManagerUser(EntityManager em) {
		this.em = em;
	}

	public Object run() {
		return em.createNativeQuery("select 1").getSingleResult();
	}
}
