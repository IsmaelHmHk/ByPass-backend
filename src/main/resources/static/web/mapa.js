// Mapa vectorial (MapLibre) con fondo claro para que destaquen las líneas.
// Teselas de OpenFreeMap (gratis, sin clave); si fallan, se pasa a OpenStreetMap en raster.

/* global maplibregl */

export const COLOR_MODO = {
  CERCANIAS: '#dc2626',
  METRO: '#1d4ed8',
  METRO_LIGERO: '#0891b2',
  BUS_EMT: '#0284c7',
  BUS_INTERURBANO: '#16a34a',
  BUS_URBANO: '#ca8a04',
  OTRO: '#64748b',
};

const ESTILO_VECTORIAL = 'https://tiles.openfreemap.org/styles/positron';
const ESTILO_RESPALDO = {
  version: 8,
  sources: {
    osm: {
      type: 'raster',
      tiles: ['https://tile.openstreetmap.org/{z}/{x}/{y}.png'],
      tileSize: 256,
      maxzoom: 19,
      attribution: '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
    },
  },
  layers: [
    { id: 'fondo', type: 'background', paint: { 'background-color': '#eef2f6' } },
    { id: 'osm', type: 'raster', source: 'osm', paint: { 'raster-saturation': -0.6, 'raster-opacity': 0.9 } },
  ],
};

const MADRID = [-3.7038, 40.4168];
const ZOOM_PARADAS = 13.5;
const vacio = () => ({ type: 'FeatureCollection', features: [] });

export class Mapa {
  constructor(contenedor, { alPulsarParada, alPulsarMapa, relleno }) {
    maplibregl.setWorkerUrl('/vendor/maplibre/maplibre-gl-csp-worker.js');
    this.alPulsarParada = alPulsarParada;
    this.alPulsarMapa = alPulsarMapa;
    this.relleno = relleno; // () => {top, bottom, left, right} libre de la hoja
    this.datos = { paradas: vacio(), ruta: vacio(), linea: vacio() };
    this.marcadores = [];
    this.respaldo = false;
    this.listo = new Promise((ok) => { this._listo = ok; });

    this.map = new maplibregl.Map({
      container: contenedor,
      style: ESTILO_VECTORIAL,
      center: MADRID,
      zoom: 12.5,
      minZoom: 8,
      maxBounds: [[-5.2, 39.5], [-2.4, 41.6]],
      attributionControl: { compact: true },
      dragRotate: false,
      pitchWithRotate: false,
    });
    this.map.touchZoomRotate.disableRotation();
    this.map.on('error', (e) => this._siFallaElEstilo(e));
    this.map.on('style.load', () => this._prepararCapas());
    this.map.on('moveend', () => this._programarParadas());
    this.map.on('click', (e) => {
      const f = this.map.queryRenderedFeatures(e.point, { layers: ['paradas-punto'] })[0];
      if (f) this.alPulsarParada(f.properties.id);
      else if (this.alPulsarMapa) this.alPulsarMapa(e.lngLat);
    });
    this.map.on('mouseenter', 'paradas-punto', () => { this.map.getCanvas().style.cursor = 'pointer'; });
    this.map.on('mouseleave', 'paradas-punto', () => { this.map.getCanvas().style.cursor = ''; });
    // Si en 8 s no ha cargado el estilo vectorial, se usa el de respaldo
    setTimeout(() => { if (!this.map.isStyleLoaded()) this._usarRespaldo(); }, 8000);
  }

  _siFallaElEstilo(e) {
    const msg = String(e && e.error && (e.error.message || e.error.status) || '');
    if (!this.respaldo && !this.map.isStyleLoaded() && /fetch|Failed|NetworkError|40\d|50\d/i.test(msg)) this._usarRespaldo();
  }

  _usarRespaldo() {
    if (this.respaldo) return;
    this.respaldo = true;
    this.map.setStyle(ESTILO_RESPALDO);
  }

  _prepararCapas() {
    const m = this.map;
    const tieneTexto = !!m.getStyle().glyphs;
    for (const [id, datos] of Object.entries(this.datos)) {
      if (!m.getSource(id)) m.addSource(id, { type: 'geojson', data: datos });
    }
    const colorModo = ['match', ['get', 'modo'], ...Object.entries(COLOR_MODO).flat(), COLOR_MODO.OTRO];

    // Recorrido de una línea (vista de línea)
    m.addLayer({ id: 'linea-borde', type: 'line', source: 'linea', layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': '#ffffff', 'line-width': ['interpolate', ['linear'], ['zoom'], 10, 5, 16, 11] } });
    m.addLayer({ id: 'linea-trazo', type: 'line', source: 'linea', layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': ['coalesce', ['get', 'color'], '#64748b'], 'line-width': ['interpolate', ['linear'], ['zoom'], 10, 3, 16, 7] } });

    // Ruta planificada
    m.addLayer({ id: 'ruta-pie', type: 'line', source: 'ruta', filter: ['==', ['get', 'tipo'], 'A_PIE'],
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': '#475569', 'line-width': 4, 'line-dasharray': [0.1, 2] } });
    m.addLayer({ id: 'ruta-borde', type: 'line', source: 'ruta', filter: ['!=', ['get', 'tipo'], 'A_PIE'],
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': '#ffffff', 'line-width': ['interpolate', ['linear'], ['zoom'], 10, 7, 16, 13] } });
    m.addLayer({ id: 'ruta-trazo', type: 'line', source: 'ruta', filter: ['!=', ['get', 'tipo'], 'A_PIE'],
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': ['coalesce', ['get', 'color'], '#2563eb'], 'line-width': ['interpolate', ['linear'], ['zoom'], 10, 4, 16, 8] } });
    m.addLayer({ id: 'ruta-paradas', type: 'circle', source: 'ruta', filter: ['==', ['geometry-type'], 'Point'],
      paint: { 'circle-radius': 6, 'circle-color': '#ffffff', 'circle-stroke-width': 3, 'circle-stroke-color': ['coalesce', ['get', 'color'], '#0f172a'] } });

    // Paradas (a partir de cierto zoom)
    m.addLayer({ id: 'paradas-punto', type: 'circle', source: 'paradas', minzoom: ZOOM_PARADAS - 0.5,
      paint: {
        'circle-radius': ['interpolate', ['linear'], ['zoom'], 13, ['case', ['get', 'tren'], 5, 3.5], 17, ['case', ['get', 'tren'], 10, 7]],
        'circle-color': colorModo,
        'circle-stroke-color': '#ffffff',
        'circle-stroke-width': ['interpolate', ['linear'], ['zoom'], 13, 1.5, 17, 2.5],
      } });
    if (tieneTexto) {
      m.addLayer({ id: 'paradas-nombre', type: 'symbol', source: 'paradas', minzoom: 15,
        layout: {
          'text-field': ['get', 'nombre'], 'text-font': ['Noto Sans Regular'], 'text-size': 12,
          'text-offset': [0, 1.1], 'text-anchor': 'top', 'text-max-width': 9, 'text-optional': true,
        },
        paint: { 'text-color': '#1e293b', 'text-halo-color': '#ffffff', 'text-halo-width': 1.6 } });
    }
    this._listo();
    this._programarParadas();
  }

  _programarParadas() {
    clearTimeout(this._tParadas);
    this._tParadas = setTimeout(() => this._cargarParadas(), 200);
  }

  async _cargarParadas() {
    if (this.map.getZoom() < ZOOM_PARADAS) return;
    const b = this.map.getBounds();
    const clave = [b.getSouth(), b.getWest(), b.getNorth(), b.getEast()].map((v) => v.toFixed(3)).join(',');
    if (clave === this._ultimaZona) return;
    this._ultimaZona = clave;
    try {
      const q = new URLSearchParams({ minLat: b.getSouth(), minLon: b.getWest(), maxLat: b.getNorth(), maxLon: b.getEast(), limite: 800 });
      const r = await fetch(`/api/v1/paradas/en-zona?${q}`);
      if (!r.ok) return;
      const paradas = await r.json();
      this.datos.paradas = {
        type: 'FeatureCollection',
        features: paradas.map((p) => {
          const modo = principal(p.modos);
          return {
            type: 'Feature',
            geometry: { type: 'Point', coordinates: [p.longitud, p.latitud] },
            properties: { id: p.idParada, nombre: p.nombre, modo, tren: modo === 'CERCANIAS' || modo === 'METRO' || modo === 'METRO_LIGERO' },
          };
        }),
      };
      this.map.getSource('paradas')?.setData(this.datos.paradas);
    } catch { /* sin conexión: se reintenta al mover el mapa */ }
  }

  /** Pinta un itinerario de /viajes. */
  pintarRuta(itinerario) {
    const features = [];
    for (const t of itinerario.tramos) {
      if (!t.geometria || t.geometria.length < 2) continue;
      const color = t.tipo === 'A_PIE' ? '#475569' : (t.color || COLOR_MODO[t.modo] || '#2563eb');
      features.push({ type: 'Feature', geometry: { type: 'LineString', coordinates: t.geometria }, properties: { tipo: t.tipo, color } });
      if (t.tipo === 'TRANSPORTE') {
        for (const p of [t.desde, t.hasta]) {
          features.push({ type: 'Feature', geometry: { type: 'Point', coordinates: [p.longitud, p.latitud] }, properties: { tipo: 'PARADA', color } });
        }
      }
    }
    this.datos.ruta = { type: 'FeatureCollection', features };
    this.map.getSource('ruta')?.setData(this.datos.ruta);
    this.encuadrar(features.flatMap((f) => f.geometry.type === 'Point' ? [f.geometry.coordinates] : f.geometry.coordinates));
  }

  /** Pinta los recorridos de una línea (/lineas/{id}). */
  pintarLinea(detalle) {
    const color = detalle.linea.color || COLOR_MODO[detalle.linea.modo];
    const features = detalle.recorridos.filter((r) => r.geometria?.length > 1).map((r) => ({
      type: 'Feature', geometry: { type: 'LineString', coordinates: r.geometria }, properties: { color },
    }));
    this.datos.linea = { type: 'FeatureCollection', features };
    this.map.getSource('linea')?.setData(this.datos.linea);
    this.encuadrar(features.flatMap((f) => f.geometry.coordinates));
  }

  limpiar() {
    this.datos.ruta = vacio();
    this.datos.linea = vacio();
    this.map.getSource('ruta')?.setData(this.datos.ruta);
    this.map.getSource('linea')?.setData(this.datos.linea);
    this.quitarMarcadores();
  }

  marcar(lon, lat, clase) {
    const el = document.createElement('div');
    el.className = `marca-punto ${clase}`;
    const mk = new maplibregl.Marker({ element: el }).setLngLat([lon, lat]).addTo(this.map);
    this.marcadores.push(mk);
    return mk;
  }

  quitarMarcadores() {
    this.marcadores.forEach((m) => m.remove());
    this.marcadores = [];
  }

  marcarYo(lon, lat) {
    if (!this._yo) {
      const el = document.createElement('div');
      el.className = 'marca-yo';
      this._yo = new maplibregl.Marker({ element: el });
    }
    this._yo.setLngLat([lon, lat]).addTo(this.map);
  }

  /** Centra en un punto dejando a la vista la parte del mapa que no tapa la hoja. */
  ir(lon, lat, zoom = 16) {
    const r = this.relleno();
    // Se usa offset y no padding: el padding de easeTo se queda fijo y se sumaría al de fitBounds
    this.map.easeTo({ center: [lon, lat], zoom: Math.max(this.map.getZoom(), zoom),
      offset: [(r.left - r.right) / 2, (r.top - r.bottom) / 2], duration: 700 });
  }

  encuadrar(coords) {
    if (!coords.length) return;
    const b = coords.reduce((acc, c) => acc.extend(c), new maplibregl.LngLatBounds(coords[0], coords[0]));
    const r = this.relleno();
    this.map.setPadding({ top: 0, bottom: 0, left: 0, right: 0 });
    this.map.fitBounds(b, { padding: { top: r.top + 30, bottom: r.bottom + 30, left: r.left + 30, right: r.right + 30 }, maxZoom: 16, duration: 700 });
  }
}

/** El modo que manda en un sitio con varios (tren antes que bus). */
export function principal(modos) {
  for (const m of ['CERCANIAS', 'METRO', 'METRO_LIGERO', 'BUS_EMT', 'BUS_INTERURBANO', 'BUS_URBANO']) {
    if (modos && modos.includes(m)) return m;
  }
  return 'OTRO';
}
