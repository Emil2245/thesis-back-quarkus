-- V029: alinea el caso Tulcán (versión 1) con los APU publicados en el proceso COTO-CSB-TU-2025-001.
-- Generado por thesis-docs/scripts/genera_migracion_tulcan.py a partir del Excel publicado.
-- Corrige: 10 APU provisionales sin datos reales, 34 filas con precio o nombre distintos del
-- publicado y 7 porcentajes de herramienta menor. Los costos los vuelve a calcular la aplicación (V030).

CREATE TEMP TABLE cmt ON COMMIT DROP AS
SELECT p.id AS presupuesto_id, b.id AS base_id
FROM proyecto pr
JOIN presupuesto p ON p.proyecto_id = pr.id AND p.version = 1
JOIN base_insumos b ON b.proyecto_id = pr.id AND b.tipo = 'PROYECTO'
WHERE pr.public_id = '0192f6c4-7c8a-7abc-8000-000000001103';

INSERT INTO insumo (public_id, base_id, codigo, tipo, descripcion, unidad, precio_unitario)
SELECT v.public_id, cmt.base_id, v.codigo, v.tipo, v.descripcion, v.unidad, v.precio
FROM cmt CROSS JOIN (VALUES
  ('0192f6c4-7c8a-7abc-8029-000000001001'::uuid, 'CMT-OF-0001', 'MATERIAL', 'Malla electrosoldada 5x10', 'm2', 4.56::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001002'::uuid, 'CMT-OF-0002', 'MATERIAL', 'Hormigón premezclado f´c= 210 kg/cm2', 'm3', 111::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001003'::uuid, 'CMT-OF-0003', 'MATERIAL', 'Tabla de Monte', 'u', 3.17::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001004'::uuid, 'CMT-OF-0004', 'MATERIAL', 'Bloque vibroprensado 15 cm', 'u', 0.49::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001005'::uuid, 'CMT-OF-0005', 'MATERIAL', 'Plancha cartón- yeso regular 2.44x1.22m x1/2"', 'm2', 3.45::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001006'::uuid, 'CMT-OF-0006', 'MATERIAL', 'Perfil stud 3 5/8", 0.4 , 2.44m', 'u', 2.77::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001007'::uuid, 'CMT-OF-0007', 'MATERIAL', 'Perfil track 3 5/8" ,0.4, 2.44m', 'u', 2.34::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001008'::uuid, 'CMT-OF-0008', 'MATERIAL', 'Lana de vidrio', 'm2', 3.8::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001009'::uuid, 'CMT-OF-0009', 'MATERIAL', 'Mortero autonivelante para pisos de alta resistencias mecánicas', 'kg', 1.84::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001010'::uuid, 'CMT-OF-0010', 'MATERIAL', 'Aditivo mejorador de adherencia- primer', 'gal', 31.65::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001011'::uuid, 'CMT-OF-0011', 'MATERIAL', 'Vinil conductivo para pisos, Tipo I en Binder Content, homogéneo, e=2mm', 'm2', 52.38::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001012'::uuid, 'CMT-OF-0012', 'MATERIAL', 'Vinil Tipo I en Binder Content, homogéneo, alto tráfico e=2mm', 'm2', 41.5::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001013'::uuid, 'CMT-OF-0013', 'MATERIAL', 'Vinil disipativo Tipo I en Binder Content para pisos,homogeneo,flexible e=2mm', 'm2', 45.6::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001014'::uuid, 'CMT-OF-0014', 'MATERIAL', 'Tira de madera, 4x5 cm (l=3m)', 'u', 0.57::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001015'::uuid, 'CMT-OF-0015', 'EQUIPO', 'Taladro perforador de hormigón', 'h', 3.13::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001016'::uuid, 'CMT-OF-0016', 'MATERIAL', 'Pernos de expansión diam 14mm L=11cm', 'u', 0.93::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001017'::uuid, 'CMT-OF-0017', 'MATERIAL', 'Perfil de aluminio l=6m', 'm', 1.91::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001018'::uuid, 'CMT-OF-0018', 'MATERIAL', 'Ángulo de aluminio 20x4mm', 'u', 8.56::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001019'::uuid, 'CMT-OF-0019', 'MATERIAL', 'Aluminio compuesto e=4mm', 'm2', 21.52::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001020'::uuid, 'CMT-OF-0020', 'MATERIAL', 'Difusor de suminsitro lineal 40"x 6"; blanca/aluminio; 1 vías aletas fijas', 'u', 116::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001021'::uuid, 'CMT-OF-0021', 'MATERIAL', 'Caja de tol galvanizado para rejilla/difusor 40"x6"', 'u', 62.2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001022'::uuid, 'CMT-OF-0022', 'MATERIAL', 'Damper metálico manual, rectangular 40”x6”; galvanizado', 'u', 30::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001023'::uuid, 'CMT-OF-0023', 'MATERIAL', 'Rejilla de extracción lineal 40"x 6"; blanca/aluminio; 1 vías aletas fijas', 'u', 59.6::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000001024'::uuid, 'CMT-OF-0024', 'MATERIAL', 'Alarma de zona de 3 gases incluye transductores y accesorios', 'u', 2961.74::numeric)
) AS v(public_id, codigo, tipo, descripcion, unidad, precio)
ON CONFLICT (base_id, codigo) DO NOTHING;

-- Filas existentes: solo cambian si conservan el nombre y el precio sembrados.
UPDATE apu_detalle d
SET descripcion = v.descripcion,
    tarifa_jornal = CASE WHEN d.tarifa_jornal IS NULL THEN NULL ELSE v.precio END,
    precio_unitario_tarifa = CASE WHEN d.precio_unitario_tarifa IS NULL THEN NULL ELSE v.precio END,
    insumo_id = i.id
FROM cmt, apu a, apu_seccion s, insumo i, (VALUES
  ('501DB9', 'MATERIAL', 1, 'Polietileno negro 400 a 600 micras de alta resistencia', 0.42::numeric, 'Polietileno negro 400 a 600 micras de alta resistencia', 0.62::numeric, 'CMT-WB-0421'),
  ('501DB9', 'MATERIAL', 2, 'Malla electrosoldada 5x10', 4.08::numeric, 'Malla electrosoldada 5x10', 4.56::numeric, 'CMT-OF-0001'),
  ('501DB9', 'MATERIAL', 3, 'Hormigón premezclado  f´c= 210 kg/cm2', 83.5::numeric, 'Hormigón premezclado f´c= 210 kg/cm2', 111::numeric, 'CMT-OF-0002'),
  ('501DOT', 'MATERIAL', 1, 'Polietileno negro 400 a 600 micras de alta resistencia', 0.51::numeric, 'Polietileno negro 400 a 600 micras de alta resistencia', 0.62::numeric, 'CMT-WB-0421'),
  ('501DOT', 'MATERIAL', 2, 'Malla electrosoldada 5x10', 4.36::numeric, 'Malla electrosoldada 5x10', 4.56::numeric, 'CMT-OF-0001'),
  ('501DOT', 'MATERIAL', 3, 'Hormigón premezclado  f´c= 210 kg/cm2', 89.75::numeric, 'Hormigón premezclado f´c= 210 kg/cm2', 111::numeric, 'CMT-OF-0002'),
  ('500CC6', 'MATERIAL', 1, 'Clavos', 1.48::numeric, 'Clavos', 1.79::numeric, 'CMT-WB-0192'),
  ('500CC6', 'MATERIAL', 2, 'Tabla de Monte', 2.53::numeric, 'Tabla de Monte', 3.17::numeric, 'CMT-OF-0003'),
  ('500CC6', 'MATERIAL', 3, 'Agua', 0.67::numeric, 'Agua', 0.9::numeric, 'MA-003'),
  ('500CC6', 'MATERIAL', 4, 'Cemento portland', 0.14::numeric, 'Cemento portland', 0.16::numeric, 'MA-035'),
  ('500CC6', 'MATERIAL', 5, 'Cuartón de encofrado', 2::numeric, 'Cuartón de encofrado', 2.5::numeric, 'CMT-WB-0233'),
  ('500CC6', 'MATERIAL', 6, 'Alambre de amarre recocido #18', 2.05::numeric, 'Alambre de amarre recocido #18', 2.56::numeric, 'CMT-WB-0093'),
  ('500CC6', 'MATERIAL', 7, 'Pingos de eucalipto', 0.75::numeric, 'Pingos de eucalipto', 0.94::numeric, 'CMT-WB-0400'),
  ('500CC6', 'MATERIAL', 8, 'Arena puesta en obra', 10::numeric, 'Arena puesta en obra', 12.5::numeric, 'MA-036'),
  ('500CC6', 'MATERIAL', 9, 'Ripio puesto en obra', 11::numeric, 'Ripio puesto en obra', 13.75::numeric, 'CMT-WB-0441'),
  ('500CC6', 'MATERIAL', 10, 'Acero de refuerzo fy=4200 kg/cm2', 0.97::numeric, 'Acero de refuerzo fy=4200 kg/cm2', 1.2::numeric, 'CMT-WB-0074'),
  ('501BFN', 'MATERIAL', 1, 'Agua', 0.67::numeric, 'Agua', 0.9::numeric, 'MA-003'),
  ('501BFN', 'MATERIAL', 2, 'Bloque vibroprensado 15 cm', 0.35::numeric, 'Bloque vibroprensado 15 cm', 0.49::numeric, 'CMT-OF-0004'),
  ('501BFN', 'MATERIAL', 3, 'Cemento portland', 0.14::numeric, 'Cemento portland', 0.16::numeric, 'MA-035'),
  ('501BFN', 'MATERIAL', 4, 'Arena puesta en obra', 11.6::numeric, 'Arena puesta en obra', 12.5::numeric, 'MA-036'),
  ('501BC8', 'MATERIAL', 1, 'Plancha cartón- yeso regular 2.44x1.22m x1/2"', 2.78::numeric, 'Plancha cartón- yeso regular 2.44x1.22m x1/2"', 3.45::numeric, 'CMT-OF-0005'),
  ('501BC8', 'MATERIAL', 2, 'Perfil stud 3 5/8", 0.4 , 2.44m', 2.13::numeric, 'Perfil stud 3 5/8", 0.4 , 2.44m', 2.77::numeric, 'CMT-OF-0006'),
  ('501BC8', 'MATERIAL', 3, 'Perfil track 3 5/8" ,0.4, 2.44m', 1.76::numeric, 'Perfil track 3 5/8" ,0.4, 2.44m', 2.34::numeric, 'CMT-OF-0007'),
  ('501BC8', 'MATERIAL', 4, 'Cinta papel 250 pies', 3.54::numeric, 'Cinta papel 250 pies', 4.58::numeric, 'CMT-WB-0187'),
  ('501BC8', 'MATERIAL', 8, 'Masilla en polvo para juntas', 0.68::numeric, 'Masilla en polvo para juntas', 0.85::numeric, 'CMT-WB-0354'),
  ('501BC8', 'MATERIAL', 9, 'Lana de vidrio', 2.89::numeric, 'Lana de vidrio', 3.8::numeric, 'CMT-OF-0008'),
  ('501BC8', 'MATERIAL', 10, 'Lija 80/100', 0.36::numeric, 'Lija 80/100', 0.45::numeric, 'CMT-WB-0330'),
  ('501AL2', 'MATERIAL', 1, 'Aditivo ligante con base a látex', 5.4::numeric, 'Aditivo ligante con base a látex', 6.75::numeric, 'MA-034'),
  ('501AL2', 'MATERIAL', 2, 'Cemento portland', 0.13::numeric, 'Cemento portland', 0.16::numeric, 'MA-035'),
  ('501AL2', 'MATERIAL', 3, 'Arena puesta en obra', 10::numeric, 'Arena puesta en obra', 12.5::numeric, 'MA-036'),
  ('501AL2', 'MATERIAL', 4, 'Agua', 0.72::numeric, 'Agua', 0.9::numeric, 'MA-003'),
  ('501A4L', 'MATERIAL', 1, 'Vinil conductivo para pisos, Tipo T, e=2mm', 52.38::numeric, 'Vinil conductivo para pisos, Tipo I en Binder Content, homogéneo, e=2mm', 52.38::numeric, 'CMT-OF-0011'),
  ('501061', 'MATERIAL', 1, 'Vinil Tipo T  homogeneo,flexible, alto tráfico e=2mm', 41.5::numeric, 'Vinil Tipo I en Binder Content, homogéneo, alto tráfico e=2mm', 41.5::numeric, 'CMT-OF-0012'),
  ('501062', 'MATERIAL', 1, 'Vinil disipativo Tipo T para pisos,homogeneo,flexible e=2mm', 45.6::numeric, 'Vinil disipativo Tipo I en Binder Content para pisos,homogeneo,flexible e=2mm', 45.6::numeric, 'CMT-OF-0013')
) AS v(apu, tipo, orden, descripcion_anterior, precio_anterior, descripcion, precio, insumo)
WHERE a.presupuesto_id = cmt.presupuesto_id AND a.codigo = v.apu
  AND s.apu_id = a.id AND s.tipo = v.tipo
  AND d.seccion_id = s.id AND d.orden = v.orden AND d.descripcion = v.descripcion_anterior
  AND coalesce(d.tarifa_jornal, d.precio_unitario_tarifa) = v.precio_anterior
  AND i.base_id = cmt.base_id AND i.codigo = v.insumo;

-- APU provisionales: se reemplazan enteros por la hoja publicada si aún conservan sus filas de relleno.
CREATE TEMP TABLE provisional ON COMMIT DROP AS
SELECT DISTINCT a.id, a.codigo
FROM cmt JOIN apu a ON a.presupuesto_id = cmt.presupuesto_id
JOIN apu_seccion s ON s.apu_id = a.id JOIN apu_detalle d ON d.seccion_id = s.id
WHERE d.descripcion LIKE 'PROVISIONAL %';

DELETE FROM apu_detalle d USING apu_seccion s, provisional p
WHERE d.seccion_id = s.id AND s.apu_id = p.id;

INSERT INTO apu_detalle (public_id, seccion_id, orden, es_herramienta_menor, descripcion, insumo_id, unidad, cantidad,
                         tarifa_jornal, rendimiento, precio_unitario_tarifa)
SELECT v.public_id, s.id, v.orden, v.insumo IS NULL, v.descripcion, i.id, v.unidad, v.cantidad,
       CASE WHEN v.tipo IN ('EQUIPO', 'MANO_OBRA') THEN v.precio END, v.rendimiento,
       CASE WHEN v.tipo IN ('MATERIAL', 'TRANSPORTE') THEN v.precio END
FROM cmt CROSS JOIN (VALUES
  ('0192f6c4-7c8a-7abc-8029-000000002001'::uuid, '500BKC', 'EQUIPO', 1, 'Herramienta Menor 5%MO', NULL::text, NULL::text, NULL::numeric, NULL::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002002'::uuid, '500BKC', 'EQUIPO', 2, 'Codal', 'CMT-WB-0009', 'h', 1::numeric, 0.1::numeric, 0.35::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002003'::uuid, '500BKC', 'MANO_OBRA', 1, 'Albañil (EO D2)', 'CMT-WB-0041', 'h', 1::numeric, 4.28::numeric, 0.35::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002004'::uuid, '500BKC', 'MANO_OBRA', 2, 'Maestro mayor en ejecución de obras civiles (EO C1)', 'MO-001', 'h', 0.1::numeric, 4.75::numeric, 0.35::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002005'::uuid, '500BKC', 'MANO_OBRA', 3, 'Peón (EO E2)', 'MO-002', 'h', 1::numeric, 4.23::numeric, 0.35::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002006'::uuid, '500BKC', 'MATERIAL', 1, 'Agua', 'MA-003', 'm3', 0.01::numeric, 0.9::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002007'::uuid, '500BKC', 'MATERIAL', 2, 'Cemento portland', 'MA-035', 'Kg', 12.5::numeric, 0.16::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002008'::uuid, '500BKC', 'MATERIAL', 3, 'Arena puesta en obra', 'MA-036', 'm3', 0.04::numeric, 12.5::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002009'::uuid, '500BKC', 'MATERIAL', 4, 'Aditivo adherente para morteros y hormigón', 'CMT-WB-0080', 'Kg', 0.25::numeric, 7.76::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002010'::uuid, '500COH', 'EQUIPO', 1, 'Herramienta Menor 5%MO', NULL::text, NULL::text, NULL::numeric, NULL::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002011'::uuid, '500COH', 'EQUIPO', 2, 'Codal', 'CMT-WB-0009', 'h', 1::numeric, 0.1::numeric, 0.4::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002012'::uuid, '500COH', 'MANO_OBRA', 1, 'Albañil (EO D2)', 'CMT-WB-0041', 'h', 1::numeric, 4.28::numeric, 0.4::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002013'::uuid, '500COH', 'MANO_OBRA', 2, 'Maestro mayor en ejecución de obras civiles (EO C1)', 'MO-001', 'h', 0.1::numeric, 4.75::numeric, 0.4::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002014'::uuid, '500COH', 'MANO_OBRA', 3, 'Peón (EO E2)', 'MO-002', 'h', 1::numeric, 4.23::numeric, 0.4::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002015'::uuid, '500COH', 'MATERIAL', 1, 'Mortero autonivelante para pisos de alta resistencias mecánicas', 'CMT-OF-0009', 'kg', 2::numeric, 1.84::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002016'::uuid, '500COH', 'MATERIAL', 2, 'Aditivo mejorador de adherencia- primer', 'CMT-OF-0010', 'gal', 0.08::numeric, 31.65::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002017'::uuid, '501DS8', 'EQUIPO', 1, 'Herramienta Menor 5%MO', NULL::text, NULL::text, NULL::numeric, NULL::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002018'::uuid, '501DS8', 'EQUIPO', 2, 'Vibrador de Concreto', 'CMT-WB-0038', 'h', 0.5::numeric, 4.02::numeric, 2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002019'::uuid, '501DS8', 'EQUIPO', 3, 'Concretera a diesel o gasolina', 'CMT-WB-0011', 'h', 0.5::numeric, 3.69::numeric, 2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002020'::uuid, '501DS8', 'MANO_OBRA', 1, 'Albañil (EO D2)', 'CMT-WB-0041', 'h', 2::numeric, 4.28::numeric, 2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002021'::uuid, '501DS8', 'MANO_OBRA', 2, 'Peón (EO E2)', 'MO-002', 'h', 3::numeric, 4.23::numeric, 2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002022'::uuid, '501DS8', 'MANO_OBRA', 3, 'Maestro mayor en ejecución de obras civiles (EO C1)', 'MO-001', 'h', 0.1::numeric, 4.75::numeric, 2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002023'::uuid, '501DS8', 'MANO_OBRA', 4, 'Encofrador o carpintero de ribera (EO D2)', 'CMT-WB-0049', 'h', 1::numeric, 4.28::numeric, 2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002024'::uuid, '501DS8', 'MATERIAL', 1, 'Cemento portland', 'MA-035', 'Kg', 412::numeric, 0.16::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002025'::uuid, '501DS8', 'MATERIAL', 2, 'Agua', 'MA-003', 'm3', 0.222::numeric, 0.9::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002026'::uuid, '501DS8', 'MATERIAL', 3, 'Tira de madera, 4x5 cm (l=3m)', 'CMT-OF-0014', 'u', 2.1::numeric, 0.57::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002027'::uuid, '501DS8', 'MATERIAL', 4, 'Tablero contrachapado 18mm industrial', 'CMT-WB-0473', 'm2', 0.3::numeric, 15.5::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002028'::uuid, '501DS8', 'MATERIAL', 5, 'Pingos de eucalipto', 'CMT-WB-0400', 'm', 2::numeric, 0.94::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002029'::uuid, '501DS8', 'MATERIAL', 6, 'Clavos', 'CMT-WB-0192', 'Kg', 0.2::numeric, 1.79::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002030'::uuid, '501DS8', 'MATERIAL', 7, 'Arena puesta en obra', 'MA-036', 'm3', 0.544::numeric, 12.5::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002031'::uuid, '501DS8', 'MATERIAL', 8, 'Ripio puesto en obra', 'CMT-WB-0441', 'm3', 0.544::numeric, 13.75::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002032'::uuid, '501DS9', 'EQUIPO', 1, 'Herramienta Menor 5%MO', NULL::text, NULL::text, NULL::numeric, NULL::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002033'::uuid, '501DS9', 'EQUIPO', 2, 'Cortadora de hierro', 'CMT-WB-0013', 'h', 1::numeric, 0.74::numeric, 0.053::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002034'::uuid, '501DS9', 'MANO_OBRA', 1, 'Fierrero (EO D2)', 'CMT-WB-0050', 'h', 1::numeric, 4.28::numeric, 0.053::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002035'::uuid, '501DS9', 'MANO_OBRA', 2, 'Maestro mayor en ejecución de obras civiles (EO C1)', 'MO-001', 'h', 0.1::numeric, 4.75::numeric, 0.053::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002036'::uuid, '501DS9', 'MANO_OBRA', 3, 'Peón (EO E2)', 'MO-002', 'h', 1::numeric, 4.23::numeric, 0.053::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002037'::uuid, '501DS9', 'MATERIAL', 1, 'Alambre de amarre recocido #18', 'CMT-WB-0093', 'Kg', 0.03::numeric, 2.56::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002038'::uuid, '501DS9', 'MATERIAL', 2, 'Acero de refuerzo fy=4200 kg/cm2', 'CMT-WB-0074', 'Kg', 1::numeric, 1.2::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002039'::uuid, '501B50', 'EQUIPO', 1, 'Herramienta Menor 5%MO', NULL::text, NULL::text, NULL::numeric, NULL::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002040'::uuid, '501B50', 'EQUIPO', 2, 'Andamio', 'EQ-003', 'h', 1::numeric, 0.1::numeric, 0.1::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002041'::uuid, '501B50', 'EQUIPO', 3, 'Soldadora eléctrica', 'CMT-WB-0031', 'h', 0.1::numeric, 2::numeric, 0.1::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002042'::uuid, '501B50', 'EQUIPO', 4, 'Equipo de pintura', 'CMT-WB-0018', 'h', 0.1::numeric, 2.37::numeric, 0.1::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002043'::uuid, '501B50', 'MANO_OBRA', 1, 'Peón (EO E2)', 'MO-002', 'h', 3::numeric, 4.23::numeric, 0.1::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002044'::uuid, '501B50', 'MANO_OBRA', 2, 'Maestro mayor en ejecución de obras civiles (EO C1)', 'MO-001', 'h', 0.1::numeric, 4.75::numeric, 0.1::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002045'::uuid, '501B50', 'MANO_OBRA', 3, 'Soldador en construcción (EO C3)', 'CMT-WB-0062', 'h', 1::numeric, 4.35::numeric, 0.1::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002046'::uuid, '501B50', 'MATERIAL', 1, 'Acero en perfiles A36', 'CMT-WB-0075', 'Kg', 1::numeric, 1.12::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002047'::uuid, '501B50', 'MATERIAL', 2, 'Electrodo 7018', 'CMT-WB-0256', 'Kg', 0.03::numeric, 5.08::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002048'::uuid, '501B50', 'MATERIAL', 3, 'Electrodo 6011', 'CMT-WB-0255', 'Kg', 0.02::numeric, 5.29::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002049'::uuid, '501B50', 'MATERIAL', 4, 'Pintura anticorrosiva', 'CMT-WB-0403', 'gal', 0.01::numeric, 23.59::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002050'::uuid, '501B50', 'MATERIAL', 5, 'Diluyente', 'CMT-WB-0246', 'gal', 0.003::numeric, 16.64::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002051'::uuid, '501DIH', 'EQUIPO', 1, 'Herramienta Menor 5%MO', NULL::text, NULL::text, NULL::numeric, NULL::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002052'::uuid, '501DIH', 'EQUIPO', 2, 'Taladro perforador de hormigón', 'CMT-OF-0015', 'h', 1::numeric, 3.13::numeric, 0.1::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002053'::uuid, '501DIH', 'MANO_OBRA', 1, 'Maestro mayor en ejecución de obras civiles (EO C1)', 'MO-001', 'h', 0.1::numeric, 4.75::numeric, 0.1::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002054'::uuid, '501DIH', 'MANO_OBRA', 2, 'Peón (EO E2)', 'MO-002', 'h', 1::numeric, 4.23::numeric, 0.1::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002055'::uuid, '501DIH', 'MANO_OBRA', 3, 'Albañil (EO D2)', 'CMT-WB-0041', 'h', 1::numeric, 4.28::numeric, 0.1::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002056'::uuid, '501DIH', 'MATERIAL', 1, 'Pernos de expansión diam 14mm L=11cm', 'CMT-OF-0016', 'u', 1::numeric, 0.93::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002057'::uuid, '501067', 'EQUIPO', 1, 'Herramienta Menor 5%MO', NULL::text, NULL::text, NULL::numeric, NULL::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002058'::uuid, '501067', 'EQUIPO', 2, 'Andamio', 'EQ-003', 'h', 2::numeric, 0.1::numeric, 0.85::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002059'::uuid, '501067', 'EQUIPO', 3, 'Taladro eléctrico', 'EQ-006', 'h', 1::numeric, 1.1::numeric, 0.85::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002060'::uuid, '501067', 'MANO_OBRA', 1, 'Maestro mayor en ejecución de obras civiles (EO C1)', 'MO-001', 'h', 0.1::numeric, 4.75::numeric, 0.85::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002061'::uuid, '501067', 'MANO_OBRA', 2, 'Instalador de revestimiento en general (EO D2)', 'MO-005', 'h', 1::numeric, 4.28::numeric, 0.85::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002062'::uuid, '501067', 'MANO_OBRA', 3, 'Peón (EO E2)', 'MO-002', 'h', 2::numeric, 4.23::numeric, 0.85::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002063'::uuid, '501067', 'MATERIAL', 1, 'Perfil de aluminio l=6m', 'CMT-OF-0017', 'm', 5.77::numeric, 1.91::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002064'::uuid, '501067', 'MATERIAL', 2, 'Ángulo de aluminio 20x4mm', 'CMT-OF-0018', 'u', 0.11::numeric, 8.56::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002065'::uuid, '501067', 'MATERIAL', 3, 'Aluminio compuesto e=4mm', 'CMT-OF-0019', 'm2', 1.2::numeric, 21.52::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002066'::uuid, '501067', 'MATERIAL', 4, 'Tacos y tornillos', 'MA-006', 'u', 20::numeric, 0.05::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002067'::uuid, '501067', 'MATERIAL', 5, 'Silicón', 'CMT-WB-0453', 'u', 0.35::numeric, 6.2::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002068'::uuid, '500BFU', 'EQUIPO', 1, 'Herramienta Menor 5%MO', NULL::text, NULL::text, NULL::numeric, NULL::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002069'::uuid, '500BFU', 'EQUIPO', 2, 'Andamio', 'EQ-003', 'h', 1::numeric, 0.1::numeric, 1.2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002070'::uuid, '500BFU', 'MANO_OBRA', 1, 'Peón (EO E2)', 'MO-002', 'h', 1::numeric, 4.23::numeric, 1.2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002071'::uuid, '500BFU', 'MANO_OBRA', 2, 'Inspector de obra (EO B3)', 'MO-014', 'h', 0.1::numeric, 4.76::numeric, 1.2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002072'::uuid, '500BFU', 'MANO_OBRA', 3, 'Hojalatero (EO D2)', 'MO-016', 'h', 1::numeric, 4.28::numeric, 1.2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002073'::uuid, '500BFU', 'MATERIAL', 1, 'Difusor de suminsitro lineal 40"x 6"; blanca/aluminio; 1 vías aletas fijas', 'CMT-OF-0020', 'u', 1::numeric, 116::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002074'::uuid, '500BFU', 'MATERIAL', 2, 'Caja de tol galvanizado para rejilla/difusor 40"x6"', 'CMT-OF-0021', 'u', 1::numeric, 62.2::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002075'::uuid, '500BFU', 'MATERIAL', 3, 'Damper metálico manual, rectangular 40”x6”; galvanizado', 'CMT-OF-0022', 'u', 1::numeric, 30::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002076'::uuid, '500BFU', 'MATERIAL', 4, 'Tornillo autoroscante 1 1/4"x6mm', 'MA-047', 'u', 4::numeric, 0.03::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002077'::uuid, '500BFV', 'EQUIPO', 1, 'Herramienta Menor 5%MO', NULL::text, NULL::text, NULL::numeric, NULL::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002078'::uuid, '500BFV', 'EQUIPO', 2, 'Andamio', 'EQ-003', 'h', 1::numeric, 0.1::numeric, 1.2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002079'::uuid, '500BFV', 'MANO_OBRA', 1, 'Inspector de obra (EO B3)', 'MO-014', 'h', 0.1::numeric, 4.76::numeric, 1.2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002080'::uuid, '500BFV', 'MANO_OBRA', 2, 'Hojalatero (EO D2)', 'MO-016', 'h', 1::numeric, 4.28::numeric, 1.2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002081'::uuid, '500BFV', 'MANO_OBRA', 3, 'Peón (EO E2)', 'MO-002', 'h', 1::numeric, 4.23::numeric, 1.2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002082'::uuid, '500BFV', 'MATERIAL', 1, 'Caja de tol galvanizado para rejilla/difusor 40"x6"', 'CMT-OF-0021', 'u', 1::numeric, 62.2::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002083'::uuid, '500BFV', 'MATERIAL', 2, 'Rejilla de extracción lineal 40"x 6"; blanca/aluminio; 1 vías aletas fijas', 'CMT-OF-0023', 'u', 1::numeric, 59.6::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002084'::uuid, '500BFV', 'MATERIAL', 3, 'Damper metálico manual, rectangular 40”x6”; galvanizado', 'CMT-OF-0022', 'u', 1::numeric, 30::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002085'::uuid, '500BFV', 'MATERIAL', 4, 'Tornillo autoroscante 1 1/4"x6mm', 'MA-047', 'u', 4::numeric, 0.03::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002086'::uuid, '504239', 'EQUIPO', 1, 'Herramienta Menor 5%MO', NULL::text, NULL::text, NULL::numeric, NULL::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002087'::uuid, '504239', 'EQUIPO', 2, 'Andamio', 'EQ-003', 'h', 1::numeric, 0.1::numeric, 12::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002088'::uuid, '504239', 'MANO_OBRA', 1, 'Inspector de obra (EO B3)', 'MO-014', 'h', 1::numeric, 4.76::numeric, 0.2::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002089'::uuid, '504239', 'MANO_OBRA', 2, 'Técnico Electromecánico de construcción (EO D2)', 'MO-015', 'h', 1::numeric, 4.28::numeric, 12::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002090'::uuid, '504239', 'MANO_OBRA', 3, 'Plomero (EO D2)', 'MO-012', 'h', 1::numeric, 4.28::numeric, 12::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002091'::uuid, '504239', 'MANO_OBRA', 4, 'Peón (EO E2)', 'MO-002', 'h', 1::numeric, 4.23::numeric, 12::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002092'::uuid, '504239', 'MATERIAL', 1, 'Alarma de zona de 3 gases incluye transductores y accesorios', 'CMT-OF-0024', 'u', 1::numeric, 2961.74::numeric, NULL::numeric),
  ('0192f6c4-7c8a-7abc-8029-000000002093'::uuid, '504239', 'MATERIAL', 2, 'Tacos y tornillos', 'MA-006', 'u', 2::numeric, 0.05::numeric, NULL::numeric)
) AS v(public_id, apu, tipo, orden, descripcion, insumo, unidad, cantidad, precio, rendimiento)
JOIN provisional p ON p.codigo = v.apu
JOIN apu_seccion s ON s.apu_id = p.id AND s.tipo = v.tipo
LEFT JOIN insumo i ON i.base_id = cmt.base_id AND i.codigo = v.insumo;

-- Insumos de relleno que ya nadie usa.
DELETE FROM insumo i USING cmt
WHERE i.base_id = cmt.base_id AND i.codigo LIKE 'CMT-PROV-%'
  AND NOT EXISTS (SELECT 1 FROM apu_detalle d WHERE d.insumo_id = i.id);

UPDATE apu a SET porcentaje_herramienta_menor = v.porcentaje
FROM cmt, (VALUES
  ('501BD7', 0.01::numeric),
  ('501BXR', 0.01::numeric),
  ('501BMK', 0.01::numeric),
  ('500ATC', 0.08::numeric),
  ('500BP2', 0.16::numeric),
  ('501BB9', 0.01::numeric),
  ('500C7C', 0.01::numeric)
) AS v(codigo, porcentaje)
WHERE a.presupuesto_id = cmt.presupuesto_id AND a.codigo = v.codigo
  AND a.porcentaje_herramienta_menor IS NULL;
