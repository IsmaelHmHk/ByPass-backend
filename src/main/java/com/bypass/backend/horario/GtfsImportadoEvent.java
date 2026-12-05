package com.bypass.backend.horario;

/** Se publica al terminar una importación GTFS: hay que reagrupar paradas y recargar horarios. */
public record GtfsImportadoEvent(String prefijo) {}
