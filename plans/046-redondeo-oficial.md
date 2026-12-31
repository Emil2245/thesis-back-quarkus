# 046 — Redondeo de los costos según los documentos publicados

- **Estado:** hecho en la rama local `fix/redondeo-oficial` (2026-12-22). Sin unir ni desplegar.
- **Sustituye** la regla de redondeo de los planes 006 y 014.

## Contexto

El motor calculaba el APU sin redondear y truncaba el precio unitario a 2 decimales. Con esa
regla el presupuesto de Tulcán daba 395 108.37 en lugar de 395 115.32 (GM-19, −6.95), y el
residual se había aceptado como un artefacto del libro.

La entidad publicó en el proceso COTO-CSB-TU-2025-001 los APU completos, con el costo de cada
fila y los subtotales. Al compararlos con el motor se vio que no era un artefacto: el truncado
estaba mal. Los documentos redondean a 2 decimales el costo de **cada fila**, la herramienta
menor y el costo indirecto, y suman esas cifras.

La comparación mostró además que el porcentaje de herramienta menor no es el mismo en todos los
APU: 5 % en general, 1 % en cinco, 8 % en uno y 16 % en otro.

## Regla

| Cifra | Cálculo |
|---|---|
| Costo hora | `cantidad × tarifa`, exacto; no se redondea antes de multiplicar |
| Costo de fila M/N | `cantidad × tarifa × rendimiento`, 2 decimales `HALF_UP` |
| Costo de fila O/P | `cantidad × precio`, 2 decimales `HALF_UP` |
| Herramienta menor | `%HM × subtotal N`, 2 decimales `HALF_UP` |
| Subtotales y CD | suma exacta |
| CI | `%CI × CD`, 2 decimales `HALF_UP` |
| CT y precio unitario | `CD + CI`; el precio unitario es el CT, sin truncar |
| Precio total del rubro | `cantidad × PU`, escala 6 |
| Capítulos y total | suma de los precios totales a escala 6; 2 decimales solo al imprimir |

El último paso importa: redondear cada renglón a 2 decimales y luego sumar da 395 115.36.

## Alcance

1. **Motor:** `CalculadorFila.redondearCosto`, `Motor`, `Consolidador`.
2. **Herramienta menor por APU:** `apu.porcentaje_herramienta_menor` (V028, nullable: hereda la
   del proyecto), `PATCH /apus/{id}/porcentaje-herramienta-menor`, y su paso por duplicar,
   versionar, plantillas y documentos.
3. **Datos de Tulcán:** V029 reemplaza los APU provisionales por los publicados. Solo toca la
   versión 1 y solo donde se conserva el valor sembrado.
4. **Recálculo único:** V030 anota los proyectos existentes y `RecalculoPendiente` los recalcula
   una vez al arrancar, para que lo guardado siga la regla nueva. Con el proyecto de Tulcán
   (298 APU) el primer arranque tarda unos 15 s más; los siguientes, nada.
5. **Documentos:** tarifa, costo hora y precio total se imprimen con todos sus decimales
   (`NumeroImpreso`), para que quien lea pueda rehacer cada operación.

**Fuera de alcance:** otras convenciones de redondeo (hay entidades que usan 3 o 4 decimales en
pasos intermedios), el cronograma y los rótulos de los formularios.

## Efecto en los proyectos existentes

Los totales de los presupuestos ya guardados cambian al desplegar. En Tulcán, de 395 108.37 a
395 115.32. Los documentos descargados antes conservan las cifras antiguas.

## Orden de despliegue

La respuesta del APU lleva dos campos nuevos y el esquema del frontend es estricto: el frontend
debe desplegarse antes que el backend o a la vez.

## Criterios de terminado

- `./gradlew :core:test --tests 'ec.uce.propuestas.motor.*'` sin fallos: GM-01 a GM-18 sobre los
  309 APU publicados, GM-19 = 395 115.32, GM-20 con los siete capítulos y GM-21 sin allowlist.
- `TulcanRecalculoCompletoIT`: recalcular la versión sembrada y una versión nueva deja 298 APU y
  el total publicado.
- `./gradlew test` sin fallos.
