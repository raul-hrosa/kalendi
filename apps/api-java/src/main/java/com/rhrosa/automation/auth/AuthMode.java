package com.rhrosa.automation.auth;

/**
 * Como a rota é tratada pela autenticação:
 * TENANT (padrão): token válido com empresa ativa, vínculo e status revalidados;
 * SESSION: token válido, empresa opcional (/auth/me, /auth/switch-tenant);
 * PLATFORM: usuário com platform_role ADMIN, sem empresa;
 * PUBLIC: sem token (health, login, webhooks).
 */
public enum AuthMode { TENANT, SESSION, PLATFORM, PUBLIC }
