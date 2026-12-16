package com.rhrosa.automation.archfixtures;

import org.springframework.beans.factory.annotation.Autowired;

import com.rhrosa.automation.contacts.ContactRepository;

/** Fixture: viola "controller não acessa repositório" e "sem injeção em campo". Não é bean. */
public class BadController {

	@Autowired
	ContactRepository contacts;
}
