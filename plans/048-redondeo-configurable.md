# 048 — Redondeo configurable por proyecto

- **Estado:** hecho (2026-12-22), en la rama local `fix/redondeo-oficial`. Falta la suite completa.
- **Generaliza** el plan 046: su regla pasa a ser la regla por defecto, no la única.
- **Especificación:** `thesis-docs/plan/roadmap/02-redondeo-configurable.md` §4.

## Motivo

El plan 046 fijó la regla con la que cierran los 309 APU publicados de Tulcán. Al comparar procesos
de más de diez entidades (`thesis-docs/plan/domain/_artifacts/estudio-redondeo-2026-12/`) se vio que
no hay una regla única, y que cambia incluso entre el referencial y la oferta de un mismo proceso.
Ninguna norma dice cómo redondear por dentro. Cada proyecto debe elegir.

## Regla

Siete puntos y un modo de empate. Cada punto es «sin redondear» (nulo) o de 2 a 5 decimales. El
precio unitario es obligatorio.

| Orden | Punto | Cálculo | Por defecto |
|---|---|---|---|
| 1 | Costo hora | `cantidad × tarifa` (equipo y mano de obra) | nulo |
| 2 | Fila y herramienta menor | `costo hora × rendimiento`; `cantidad × precio`; `%HM × subtotal N` | 2 |
| 3 | Subtotales M, N, O, P | suma de filas; N se cierra antes de calcular la herramienta menor | nulo |
| 4 | Costo directo | `M + N + O + P` | nulo |
| 5 | Costo indirecto | `%CI × costo directo` | 2 |
| 6 | Precio unitario | `costo directo + costo indirecto` | 2 |
| 7 | Renglón | `cantidad × precio unitario` | nulo |

Cada punto se redondea una vez y el siguiente parte del valor ya redondeado. Lo que no se redondea se
arrastra exacto en memoria; a 6 decimales solo se lleva al guardar. El costo total es la suma del
directo y el indirecto, sin redondeo propio: por eso puede diferir del precio unitario.

**Empates** (un 5 exacto al final): hacia arriba (`HALF_UP`, 15.425 → 15.43, por defecto y en los
proyectos existentes) o al par (`HALF_EVEN`, 15.42). Vale para los siete puntos. Se elige aparte y no
cambia el nombre del perfil. Se añadió el 2026-12-22: el proyecto grande de la UPEC cuadra en sus 818
costos directos solo al par (811 hacia arriba). Lo guardado a escala 6, el cierre del cronograma y la
impresión siguen con `HALF_UP`.

## Evidencia

| Perfil | Hora | Fila | Subt. | CD | CI | Precio | Renglón | Dónde se observó |
|---|---|---|---|---|---|---|---|---|
| `CADA_COSTO_A_2` (por defecto) | — | 2 | — | — | 2 | 2 | — | Tulcán, 309 de 309 |
| `COSTO_HORA_Y_CADA_COSTO_A_2` | 2 | 2 | — | — | 2 | 2 | 2 | Quero, 439 de 439; Puyo |
| `FILAS_A_4` | — | 4 | — | 2 | 2 | 2 | — | UPEC grande (empates al par); EPMMOP |
| `SOLO_PRECIO_FINAL` | — | — | — | — | — | 2 | — | Quinindé, 632 de 632; Daule 2025-03 |
| `ESCALONADO_4_3_2` | — | — | 4 | 3 | 3 | 2 | — | Daule 2025-01 y 2025-02 |
| `PRECIO_A_5` | — | 2 | — | — | — | 5 | — | UPEC pequeño, 11 de 11 |

Las cifras salen de los programas del estudio. Repetirlas con el motor real es la etapa 3 del plan
general y queda fuera de este.

## Cambios

1. **Motor:** `ReglaRedondeo` (los siete puntos y `empates`) dentro de `ParametrosCalculo`; `PerfilRedondeo`
   (catálogo). `ApuCalculado.precioUnitario` es el único origen del precio: `Consolidador` lo usa tal
   cual y desaparece `setScale(2, UNNECESSARY)`.
2. **Base de datos (V032):** ocho columnas en `parametros_proyecto` con `CHECK`; `apu.precio_unitario`;
   los porcentajes de indirecto y de herramienta menor pasan de `NUMERIC(5,4)` a `NUMERIC(7,6)`.
   No inserta filas.
3. **Por qué se guarda `apu.precio_unitario`:** redondear el costo total ya guardado a 6 decimales
   redondea dos veces. Con un costo exacto de 10.0049999996, la base guarda 10.005000 y el precio
   saldría 10.01 en lugar de 10.00.
4. **API:** `reglaRedondeo` en `GET/PUT /proyectos/{id}/parametros`; `GET /config/perfiles-redondeo`;
   `precioUnitario` en las respuestas del APU. El perfil no se guarda: se deduce de los siete puntos.
   Si el `PUT` envía la regla, los ocho campos son obligatorios; si la omite, se conserva.
5. **Documentos:** el contrato lleva la regla. El precio unitario se imprime con sus decimales; los
   importes redondeados, con los del punto, y los que no se redondean, con todos los suyos (hasta 6).
   Un contrato sin regla se imprime como antes.
6. **Plantillas de proyecto:** el snapshot guarda la regla y crear desde la plantilla la aplica. Una
   plantilla anterior, sin regla, usa la regla por defecto. Al crear el proyecto se consolida también
   el presupuesto: antes los renglones quedaban con precio 0 hasta la primera edición.

## Decisiones

- **Versiones.** El sistema no tiene versiones cerradas: todas se pueden editar y todas usan los
  parámetros del proyecto. Cambiar la regla recalcula todas, igual que el % de herramienta menor.
  Dejar una sin recalcular mostraría cifras viejas en el presupuesto y nuevas en el desglose del APU.
  Congelar una versión exige guardar en ella la regla y los porcentajes: es otro plan.
- **Copiar un proyecto** no existe como operación propia. Una versión nueva comparte los parámetros
  del proyecto; la plantilla de proyecto lleva la regla (punto 6).
- **Resumen por componente.** La diferencia entre el precio y el costo total va en la línea del costo
  indirecto, que ya se calculaba como el resto hasta el total.
- **Fuera de alcance:** truncado, una regla aparte para la herramienta menor y la
  regla por defecto en los parámetros del sistema.

## Despliegue

`reglaRedondeo` y `precioUnitario` son campos nuevos y el esquema del frontend es estricto: el
frontend se despliega antes que el backend o a la vez. Core y Documentos se despliegan juntos.

## Criterios de terminado

- `./gradlew :core:test --tests 'ec.uce.propuestas.motor.*'` sin fallos y sin tocar valores esperados:
  309 de 309 APU de Tulcán y 395 115.32.
- `ReglaRedondeoTest`: cada punto por separado y cada perfil con su cuenta a mano.
- `ReglaRedondeoProyectoIT`: la regla por la API, con recálculo, precio a 5 decimales de principio a
  fin y 0.127998 de ida y vuelta.
- `TulcanRecalculoCompletoIT` sin cambios en sus valores.
- `./gradlew test` sin fallos.
