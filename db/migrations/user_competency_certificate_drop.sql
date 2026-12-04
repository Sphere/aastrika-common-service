-- The RC-proxy-mapper competency certificate flow was replaced by the Sunbird RC registry flow
-- (registry_certificate). Its table is no longer read or written.
-- Run manually per environment (spring.jpa.hibernate.ddl-auto is none — see TRIAGE T-002).
DROP TABLE IF EXISTS user_competency_certificate;
