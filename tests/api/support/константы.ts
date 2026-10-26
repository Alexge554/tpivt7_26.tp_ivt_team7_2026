/**
 * Имена, которые backend задаёт в контракте (core: SessionCookieService, SecurityConfig).
 * Держим их в одном месте, чтобы спеки не расходились по строкам.
 */
export const SESSION_COOKIE_NAME = 'autoreview_session';
export const CSRF_COOKIE_NAME = 'XSRF-TOKEN';
export const CSRF_HEADER_NAME = 'X-XSRF-TOKEN';

/** Временная HttpSession на время OAuth (Spring Boot, server.servlet.session.cookie.name). */
export const OAUTH_SESSION_COOKIE_NAME = 'JSESSIONID';
