-- V035: proyectos de ejemplo (plan 055). Un SUPER_ADMIN marca un proyecto suyo y cualquier usuario puede
-- llevarse una copia. Los ejemplos no son migraciones: los carga scripts/cargar-ejemplos.sh.
ALTER TABLE proyecto ADD COLUMN disponible_para_copiar BOOLEAN NOT NULL DEFAULT FALSE;
