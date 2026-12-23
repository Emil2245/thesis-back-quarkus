package ec.uce.propuestas.proyecto.ejemplo;

import jakarta.validation.constraints.Size;

/** Sin nombre, la copia lleva el del original. */
public record CopiarEjemploRequest(@Size(max = 200) String nombre) {}
