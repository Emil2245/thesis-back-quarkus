-- Base central: Cubiertas UPEC (LICO-UPEC-2026-004) (plan 060).
-- Generado por scripts/genera_semillas.py; no editar a mano. Lo carga scripts/cargar-catalogo.sh.
-- La fecha de cada precio es la de publicación del proceso, 2026-10-20. Si la base ya está o un administrador
-- la borró, no se toca nada: desde la primera carga la mantiene él.

DO $catalogo$
DECLARE
  _nombre CONSTANT TEXT := 'Cubiertas UPEC (LICO-UPEC-2026-004)';
  _base BIGINT;
BEGIN
-- Hace esperar a otra carga simultánea, que después encuentra la base y no la repite.
PERFORM pg_advisory_xact_lock(hashtext('semillas/catalogo'));

IF EXISTS (SELECT 1 FROM base_insumos WHERE public_id = '0192f6c4-7c8a-7abc-8102-010000000001') THEN
  RAISE NOTICE 'Base central «%»: ya estaba; no se toca', _nombre;
  RETURN;
ELSIF EXISTS (SELECT 1 FROM log_actividad WHERE evento = 'admin.base_editada'
    AND entidad_public_id = '0192f6c4-7c8a-7abc-8102-010000000001' AND detalle->>'operacion' = 'borrar') THEN
  RAISE NOTICE 'Base central «%»: un administrador la borró; no se repone', _nombre;
  RETURN;
END IF;

INSERT INTO base_insumos (public_id, nombre, tipo) VALUES ('0192f6c4-7c8a-7abc-8102-010000000001', _nombre, 'CENTRAL')
RETURNING id INTO _base;

INSERT INTO insumo (public_id, base_id, codigo, tipo, descripcion, unidad, precio_unitario, updated_at)
SELECT ('0192f6c4-7c8a-7abc-8102-02' || lpad(v.n::text, 10, '0'))::uuid, _base, v.codigo, v.tipo, v.descripcion, v.unidad, v.precio, timestamptz '2026-10-20 12:00-05'
FROM (VALUES
(1,'EQ-0001','EQUIPO','Martillo neumatico','h',4.85),
(2,'MO-0001','MANO_OBRA','Peon en general (Estr. Oc. E2)','h',4.34),
(3,'MO-0002','MANO_OBRA','Ayudante (Estr.Oc E2)','h',4.34),
(4,'MO-0003','MANO_OBRA','MAESTRO MAYOR','h',4.87),
(5,'EQ-0002','EQUIPO','HIDROLAVADORA','h',3.53),
(6,'EQ-0003','EQUIPO','Amoladora','h',1.55),
(7,'MAT-0001','MATERIAL','Disco de copa con cerda metálica 4''''','u',5.5),
(8,'MO-0004','MANO_OBRA','ALBAÑIL','h',4.39),
(9,'MAT-0002','MATERIAL','Mortero autonivelante','kg',0.15),
(10,'MAT-0003','MATERIAL','AGUA','m3',0.32),
(11,'EQ-0004','EQUIPO','AMOLADORA','h',1.45),
(12,'MO-0005','MANO_OBRA','Hojalatero (Estr. Oc. D2)','h',4.39),
(14,'EQ-0006','EQUIPO','CONCRETERA','h',6),
(15,'MAT-0004','MATERIAL','ESTUCO PARA EXTERIOR','saco',22),
(16,'MAT-0005','MATERIAL','Resina vinil acrílica','kg',5.9),
(17,'MO-0006','MANO_OBRA','PEON E2','h',4.34),
(18,'MO-0007','MANO_OBRA','INSTALADOR DE REVESTIMIENTO EN GENERAL D2','h',4.39),
(19,'MAT-0006','MATERIAL','Agua','m3',0.22),
(20,'MAT-0007','MATERIAL','IMPERMEABILIZANTE ELASTOMÉRICO PARA LOSAS','L',7.05),
(21,'MAT-0008','MATERIAL','MALLA IMPERMEABILIZANTE; ANCHO MÍNIMO=1.50 M','m2',1.11),
(22,'MAT-0009','MATERIAL','Rejilla de aluminio tipo cúpula 110mm','u',24.73),
(23,'MAT-0010','MATERIAL','Lámina de tool','m',2.8),
(24,'MAT-0011','MATERIAL','Taco fisher con tornillo','u',0.25),
(25,'EQ-0007','EQUIPO','SOPLETE A GAS','h',1.28),
(26,'MAT-0012','MATERIAL','Lamina impermeable asfaltica (Inc. imprimante y material de pagado)','m2',17.25)
) v(n, codigo, tipo, descripcion, unidad, precio)
ORDER BY v.n;

RAISE NOTICE 'Base central «%»: 25 insumos cargados', _nombre;
END $catalogo$;
