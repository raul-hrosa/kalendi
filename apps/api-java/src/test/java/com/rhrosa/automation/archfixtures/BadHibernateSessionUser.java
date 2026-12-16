package com.rhrosa.automation.archfixtures;

import org.hibernate.StatelessSession;

/** Fixture: sessão do Hibernate fora do repositório. Não é bean. */
public class BadHibernateSessionUser {

	private final StatelessSession session;

	public BadHibernateSessionUser(StatelessSession session) {
		this.session = session;
	}

	public Object run() {
		return session.createNativeQuery("select 1", Integer.class).getSingleResult();
	}
}
