-- Findings carry the fixed version reported by the scanner, when there is one.
-- Additive and nullable: existing findings stay valid with no fixed version.

alter table findings add column fixed_version text;
