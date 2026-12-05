// ByPass · web de pruebas. Sin frameworks ni build: módulos ES servidos por el propio backend.
// Todo el texto que viene de la API se pinta con textContent (nunca innerHTML), por el chat.

import { api, haySesion } from './api.js';
import { Mapa, COLOR_MODO, principal } from './mapa.js';

// ================================================================== utilidades DOM

function h(tag, attrs = {}, ...hijos) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === undefined || v === null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k === 'style') for (const [p, val] of Object.entries(v)) el.style.setProperty(p, val);
    else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (v === true) el.setAttribute(k, '');
    else el.setAttribute(k, v);
  }
  for (const c of hijos.flat(Infinity)) {
    if (c === null || c === undefined || c === false) continue;
    el.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return el;
}

// Iconos (texto fijo, sin datos de usuario)
const ICONOS = {
  estrella: '<svg viewBox="0 0 24 24"><path d="M12 3l2.8 5.7 6.2.9-4.5 4.4 1.1 6.2L12 17.3 6.4 20.2l1.1-6.2L3 9.6l6.2-.9z"/></svg>',
  ruta: '<svg viewBox="0 0 24 24"><circle cx="6" cy="19" r="2.5"/><circle cx="18" cy="5" r="2.5"/><path d="M8.5 19H15a3.5 3.5 0 000-7H9a3.5 3.5 0 010-7h6.5"/></svg>',
  pie: '<svg viewBox="0 0 24 24"><circle cx="13" cy="4" r="2"/><path d="M10 21l2-6-3-3 1-5 4 3 3 1M8 12l-2 3"/></svg>',
  flecha: '<svg viewBox="0 0 24 24"><path d="M9 6l6 6-6 6"/></svg>',
  aviso: '<svg viewBox="0 0 24 24"><path d="M12 3l10 18H2z"/><path d="M12 10v4M12 17.5v.5"/></svg>',
  info: '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.5v.5"/></svg>',
  enviar: '<svg viewBox="0 0 24 24"><path d="M4 12l16-8-6 16-2-7z"/></svg>',
  cambiar: '<svg viewBox="0 0 24 24"><path d="M7 4v16M7 20l-3-3M7 20l3-3M17 20V4M17 4l-3 3M17 4l3 3"/></svg>',
  yo: '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="3.5"/><circle cx="12" cy="12" r="7.5"/></svg>',
  mapa: '<svg viewBox="0 0 24 24"><path d="M9 4L3 6v14l6-2 6 2 6-2V4l-6 2z"/><path d="M9 4v14M15 6v14"/></svg>',
  chat: '<svg viewBox="0 0 24 24"><path d="M4 5h16v11H8l-4 4z"/></svg>',
};
function icono(nombre) {
  const t = document.createElement('template');
  t.innerHTML = ICONOS[nombre];
  return t.content.firstChild;
}

const $ = (sel) => document.querySelector(sel);
const contenido = $('#contenido');
const esEscritorio = () => window.matchMedia('(min-width: 900px)').matches;

function toast(texto, ms = 3200) {
  const t = $('#toast');
  t.textContent = texto;
  t.hidden = false;
  clearTimeout(toast._t);
  toast._t = setTimeout(() => { t.hidden = true; }, ms);
}

const NOMBRE_MODO = {
  CERCANIAS: 'Cercanías', METRO: 'Metro', METRO_LIGERO: 'Metro Ligero',
  BUS_EMT: 'EMT', BUS_INTERURBANO: 'Interurbano', BUS_URBANO: 'Bus urbano', OTRO: 'Transporte',
};
const LETRA_MODO = { CERCANIAS: 'C', METRO: 'M', METRO_LIGERO: 'ML', BUS_EMT: 'EMT', BUS_INTERURBANO: 'BUS', BUS_URBANO: 'BUS', OTRO: '·' };

function chipLinea(l, alPulsar) {
  const codigo = l.codigo || l.linea || '?';
  const el = h(alPulsar ? 'button' : 'span', {
    class: 'chip-linea' + (l.modo === 'METRO' ? ' metro' : ''),
    style: { background: l.color || COLOR_MODO[l.modo] || '#64748b', color: l.colorTexto || '#fff' },
    title: `${NOMBRE_MODO[l.modo] || ''} ${codigo}`.trim(),
    onclick: alPulsar ? (e) => { e.stopPropagation(); alPulsar(); } : null,
  }, codigo);
  return el;
}

function insigniaModo(modo) {
  return h('span', { class: 'modo-punto', style: { background: COLOR_MODO[modo] || COLOR_MODO.OTRO } }, LETRA_MODO[modo] || '·');
}

function avisoCaja(a) {
  return h('div', { class: `aviso ${a.gravedad}` }, icono('aviso'),
    h('div', {}, h('b', {}, a.linea ? `${a.linea}: ` : ''), a.descripcion || tipoAviso(a.tipo),
      a.fuente === 'COMUNIDAD' ? h('div', { class: 'sub' }, `Reportado por viajeros · ${a.estado === 'CONFIRMADO' ? 'confirmado' : 'sin confirmar'}`) : null,
      a.fuente === 'CHAT' ? h('div', { class: 'sub' }, 'Detectado automáticamente en el chat de la línea') : null));
}
const DIA_TIPO = { LABORABLE: 'Los laborables', SABADO: 'Los sábados', FESTIVO: 'Los domingos y festivos' };
/** "Suele ir con X min" a partir del historial de retrasos (solo líneas con tiempo real). */
function puntualidadCaja(p) {
  if (!p) return null;
  return h('div', { class: 'aviso info' }, icono('info'),
    h('div', {}, p.resumen || `Sin datos suficientes para esta hora`,
      h('div', { class: 'sub' }, `${DIA_TIPO[p.tipoDia] || ''}: ${p.pctPuntuales}% de ${p.viajes} trenes a su hora (últimas ${Math.round(p.dias / 7)} semanas)`)));
}
const tipoAviso = (t) => ({ RETRASO: 'Retrasos', AVERIA_TREN: 'Avería', INFRAESTRUCTURA: 'Problema en la vía', AGLOMERACION: 'Aglomeración', CORTE_VIA: 'Corte de vía' }[t] || 'Incidencia');

const cargando = (texto = 'Cargando') => h('div', { class: 'cargando' }, texto);
const ahoraHHMM = () => new Date().toLocaleTimeString('es-ES', { hour: '2-digit', minute: '2-digit' });
function minutosHasta(hhmm) {
  if (!hhmm) return null;
  const [hh, mm] = hhmm.split(':').map(Number);
  const ahora = new Date();
  let d = hh * 60 + mm - (ahora.getHours() * 60 + ahora.getMinutes());
  if (d < -720) d += 1440;
  return d;
}

// ================================================================== hoja inferior

const hoja = $('#hoja');
// "alta" llega justo hasta debajo del buscador
const ALTURAS = {
  baja: () => 150,
  media: () => Math.round(window.innerHeight * 0.46),
  alta: () => window.innerHeight - Math.round($('.barra').getBoundingClientRect().bottom) - 10,
};
let alturaActual = 'media';

function fijarAltura(nombre) {
  alturaActual = nombre;
  hoja.dataset.altura = nombre;
  document.body.dataset.altura = nombre;
  document.documentElement.style.setProperty('--hoja-visible', `${ALTURAS[nombre]()}px`);
}

(function arrastreHoja() {
  const asa = $('#asa');
  let inicioY = 0, inicioVisible = 0, moviendo = false;
  const visible = () => ALTURAS[alturaActual]();
  asa.addEventListener('pointerdown', (e) => {
    moviendo = true; inicioY = e.clientY; inicioVisible = visible();
    hoja.classList.add('arrastrando'); asa.setPointerCapture(e.pointerId);
  });
  asa.addEventListener('pointermove', (e) => {
    if (!moviendo) return;
    const v = Math.min(ALTURAS.alta(), Math.max(110, inicioVisible + (inicioY - e.clientY)));
    document.documentElement.style.setProperty('--hoja-visible', `${v}px`);
  });
  const soltar = (e) => {
    if (!moviendo) return;
    moviendo = false; hoja.classList.remove('arrastrando');
    const dy = inicioY - e.clientY;
    if (Math.abs(dy) < 6) { // toque: alterna
      fijarAltura(alturaActual === 'alta' ? 'media' : alturaActual === 'media' ? 'alta' : 'media');
      return;
    }
    const v = inicioVisible + dy;
    const cerca = Object.keys(ALTURAS).reduce((a, b) => Math.abs(ALTURAS[a]() - v) < Math.abs(ALTURAS[b]() - v) ? a : b);
    fijarAltura(cerca);
  };
  asa.addEventListener('pointerup', soltar);
  asa.addEventListener('pointercancel', soltar);
  window.addEventListener('resize', () => fijarAltura(alturaActual));
})();

// ================================================================== mapa

let modoElegir = null; // función a la que llamar cuando se toca el mapa para elegir un punto
const mapa = new Mapa('mapa', {
  alPulsarParada: (id) => { if (modoElegir) modoElegir({ parada: id }); else abrir('parada', { id }); },
  alPulsarMapa: (lngLat) => { if (modoElegir) modoElegir({ lngLat }); },
  relleno: () => esEscritorio()
    ? { top: 20, bottom: 20, left: 440, right: 20 }
    : { top: 80, bottom: ALTURAS[alturaActual](), left: 10, right: 10 },
});

let yo = null; // {lat, lon}
function ubicarme({ centrar = true } = {}) {
  return new Promise((ok) => {
    if (!navigator.geolocation) { toast('Tu navegador no permite saber tu ubicación'); return ok(null); }
    navigator.geolocation.getCurrentPosition((pos) => {
      yo = { lat: pos.coords.latitude, lon: pos.coords.longitude };
      mapa.marcarYo(yo.lon, yo.lat);
      if (centrar) mapa.ir(yo.lon, yo.lat, 15.5);
      ok(yo);
    }, () => { toast('No se ha podido obtener tu ubicación'); ok(null); }, { enableHighAccuracy: true, timeout: 10000, maximumAge: 30000 });
  });
}
$('#btn-ubicacion').addEventListener('click', async () => {
  await ubicarme();
  if (pila.at(-1)?.nombre === 'inicio') abrir('inicio', {}, { reemplazar: true });
});

// ================================================================== navegación

const pila = [];
let limpiezas = [];
const alSalir = (fn) => limpiezas.push(fn);

function abrir(nombre, args = {}, { reemplazar = false } = {}) {
  limpiezas.forEach((f) => { try { f(); } catch { /* nada */ } });
  limpiezas = [];
  modoElegir = null;
  if (reemplazar) pila.pop();
  pila.push({ nombre, args });
  if (!reemplazar) history.pushState({ n: pila.length }, '');
  $('#btn-atras').hidden = pila.length <= 1;
  contenido.scrollTop = 0;
  VISTAS[nombre](args);
}

function atras() {
  if (pila.length <= 1) return;
  pila.pop();
  const { nombre, args } = pila.pop();
  limpiezas.forEach((f) => { try { f(); } catch { /* nada */ } });
  limpiezas = [];
  pila.push({ nombre, args });
  $('#btn-atras').hidden = pila.length <= 1;
  VISTAS[nombre](args);
}
$('#btn-atras').addEventListener('click', () => history.back());
window.addEventListener('popstate', () => atras());

/** replaceChildren que ignora null/false (si no, el navegador pinta "null"). */
function poner(el, ...nodos) {
  el.replaceChildren(...nodos.flat(Infinity).filter((n) => n !== null && n !== undefined && n !== false));
}
function pintar(...nodos) {
  poner(contenido, ...nodos);
}

// ================================================================== buscador superior

(function buscador() {
  const q = $('#q'), res = $('#resultados'), limpiar = $('#btn-limpiar');
  let t = null, ultima = '';
  const cerrar = () => { res.hidden = true; };
  const vaciar = () => { cerrar(); q.value = ''; limpiar.hidden = true; q.blur(); };
  q.addEventListener('input', () => {
    limpiar.hidden = !q.value;
    clearTimeout(t);
    t = setTimeout(async () => {
      const texto = q.value.trim();
      if (texto.length < 2) { cerrar(); return; }
      ultima = texto;
      try {
        const r = await api('/buscar', { params: { q: texto, limite: 8 } });
        if (texto !== ultima) return;
        const filas = [];
        if (r.lineas.length) {
          filas.push(h('h4', {}, 'Líneas'));
          filas.push(h('div', { class: 'lineas', style: { padding: '4px 16px 10px' } },
            r.lineas.map((l) => chipLinea(l, () => { vaciar(); abrir('linea', { id: l.idLinea }); }))));
        }
        if (r.paradas.length) {
          filas.push(h('h4', {}, 'Paradas y estaciones'));
          for (const s of r.paradas) filas.push(filaSitio(s, () => { vaciar(); abrir('parada', { id: s.idParada }); }));
        }
        if (!filas.length) filas.push(h('div', { class: 'vacio' }, `Nada encontrado para “${texto}”`));
        poner(res, ...filas);
        res.hidden = false;
      } catch (e) { toast(e.message); }
    }, 220);
  });
  q.addEventListener('keydown', (e) => { if (e.key === 'Escape') { cerrar(); q.blur(); } });
  q.addEventListener('focus', () => { if (res.childElementCount && q.value.trim().length >= 2) res.hidden = false; });
  limpiar.addEventListener('click', () => { q.value = ''; limpiar.hidden = true; cerrar(); q.focus(); });
  document.addEventListener('pointerdown', (e) => { if (!e.target.closest('.barra')) cerrar(); });
})();

function filaSitio(s, alPulsar, extra) {
  const modo = principal(s.modos);
  return h('button', { class: 'fila', onclick: alPulsar },
    insigniaModo(modo),
    h('div', { class: 'crece' },
      h('div', { class: 'titulo' }, s.nombre),
      h('div', { class: 'detalle' },
        [s.minutosAndando ? `${s.minutosAndando} min andando · ` : '', (s.modos || []).map((m) => NOMBRE_MODO[m]).join(' · ')].join('')),
      s.lineas?.length ? h('div', { class: 'lineas' }, s.lineas.slice(0, 12).map((l) => chipLinea(l))) : null,
      extra || null));
}

// ================================================================== vistas

const VISTAS = {};

// ---------------------------------------------------------------- inicio
VISTAS.inicio = async () => {
  mapa.limpiar();
  fijarAltura('media');
  const cerca = h('div', {}, yo ? cargando() : h('button', { class: 'btn', onclick: async () => { if (await ubicarme()) abrir('inicio', {}, { reemplazar: true }); } }, icono('yo'), 'Ver lo que tengo cerca'));
  const estado = h('div');
  const favs = h('div');
  pintar(
    h('button', { class: 'punto solo', style: { margin: '6px 0 4px' }, onclick: () => abrir('planificador', {}) },
      h('span', { class: 'vacio-txt' }, '¿A dónde vas?')),
    estado,
    favs,
    h('h3', {}, 'Cerca de ti'),
    cerca,
  );

  api('/estado').then((e) => {
    const caducados = (e.horarios || []).filter((f) => !f.vigenteHoy);
    if (caducados.length) {
      estado.replaceChildren(h('div', { class: 'aviso info' }, icono('info'),
        h('div', {}, 'Horarios caducados de ', caducados.map((f) => nombrePrefijo(f.prefijo)).join(', '),
          '. Se usan los del último periodo válido mientras se actualizan.')));
    }
  }).catch(() => {});

  if (haySesion()) {
    Promise.all([api('/favoritos/paradas', { sesion: true, params: { llegadas: false } }), api('/favoritos/rutas/estado', { sesion: true })])
      .then(([paradas, rutas]) => {
        const nodos = [];
        if (rutas.length) {
          nodos.push(h('h3', {}, 'Tus rutas'));
          for (const r of rutas) nodos.push(filaEstadoRuta(r));
        }
        if (paradas.length) {
          nodos.push(h('h3', {}, 'Tus paradas'));
          for (const p of paradas) {
            nodos.push(h('button', { class: 'fila', onclick: () => abrir('parada', { id: p.idParada }) },
              h('span', { class: 'estrella activa' }, icono('estrella')),
              h('div', { class: 'crece' }, h('div', { class: 'titulo' }, p.alias || p.nombre), p.alias ? h('div', { class: 'detalle' }, p.nombre) : null),
              icono('flecha')));
          }
        }
        favs.replaceChildren(...nodos);
      }).catch(() => {});
  }

  if (yo) {
    try {
      const sitios = await api('/paradas/cercanas', { params: { lat: yo.lat, lon: yo.lon, radio: 700, limite: 8, llegadas: true } });
      cerca.replaceChildren(...(sitios.length ? sitios.map((s) => filaSitio(s, () => abrir('parada', { id: s.idParada }),
        s.proximas?.length ? h('div', { class: 'detalle', style: { 'margin-top': '6px' } },
          s.proximas.slice(0, 3).map((l) => `${l.linea} ${l.minutos === 0 ? 'ya' : l.minutos + ' min'}`).join(' · ')) : null))
        : [h('div', { class: 'vacio' }, 'No hay paradas a menos de 700 m.')]));
    } catch (e) { cerca.replaceChildren(h('div', { class: 'vacio' }, e.message)); }
  }
};

const nombrePrefijo = (p) => ({ madrid_renfe_: 'Cercanías', madrid_metro_: 'Metro', madrid_ml_: 'Metro Ligero', madrid_emt_: 'EMT', madrid_interurbanos_: 'interurbanos', madrid_urbanos_: 'urbanos' }[p] || p);

const ESTADO_RUTA = {
  OK: ['verde', 'Todo normal'], AVISO: ['naranja', 'Avisos'], RETRASOS: ['naranja', 'Retrasos'],
  ALTERADO: ['roja', 'Alterada'], SIN_SERVICIO: ['', 'Sin servicio'], SIN_DATOS: ['', 'Sin datos'],
};
function filaEstadoRuta(e) {
  const [color, texto] = ESTADO_RUTA[e.estado] || ['', e.estado];
  return h('button', { class: 'fila', onclick: () => abrir('planificador', { desde: puntoDesdeValor(e.ruta.desde, e.ruta.nombreDesde), hasta: puntoDesdeValor(e.ruta.hasta, e.ruta.nombreHasta), buscar: true }) },
    icono('ruta'),
    h('div', { class: 'crece' },
      h('div', { class: 'titulo' }, e.ruta.nombre, ' ', h('span', { class: `etiqueta ${color}` }, texto)),
      h('div', { class: 'detalle' }, e.mensaje || '')),
    icono('flecha'));
}

function puntoDesdeValor(valor, nombre) {
  if (valor.includes(',')) {
    const [lat, lon] = valor.split(',').map(Number);
    return { valor, nombre: nombre || 'Ubicación', lat, lon };
  }
  return { valor, nombre: nombre || valor };
}

// ---------------------------------------------------------------- parada
VISTAS.parada = async ({ id }) => {
  mapa.limpiar();
  fijarAltura('media');
  pintar(cargando());
  let ficha, panel;
  try {
    [ficha, panel] = await Promise.all([api(`/paradas/${encodeURIComponent(id)}`), api(`/paradas/${encodeURIComponent(id)}/llegadas`, { params: { limite: 24 } })]);
  } catch (e) { pintar(h('div', { class: 'vacio' }, e.message)); return; }
  mapa.ir(ficha.longitud, ficha.latitud, 16);
  mapa.marcar(ficha.longitud, ficha.latitud, 'hasta');

  const modos = [...new Set([ficha.modo, ...ficha.mismoSitio.flatMap((s) => s.modos)])];
  const todas = [...ficha.lineas, ...ficha.mismoSitio.flatMap((s) => s.lineas)];
  const lineas = [...new Map(todas.map((l) => [l.operador + l.codigo, l])).values()];

  const estrella = h('button', { class: 'icono-btn estrella', 'aria-label': 'Guardar en favoritas' }, icono('estrella'));
  let esFavorita = false;
  if (haySesion()) {
    api('/favoritos/paradas', { sesion: true, params: { llegadas: false } }).then((f) => {
      esFavorita = f.some((p) => p.idParada === ficha.idParada);
      estrella.classList.toggle('activa', esFavorita);
    }).catch(() => {});
  }
  estrella.addEventListener('click', async () => {
    try {
      if (esFavorita) await api(`/favoritos/paradas/${encodeURIComponent(ficha.idParada)}`, { metodo: 'DELETE', sesion: true });
      else await api(`/favoritos/paradas/${encodeURIComponent(ficha.idParada)}`, { metodo: 'PUT', sesion: true });
      esFavorita = !esFavorita;
      estrella.classList.toggle('activa', esFavorita);
      toast(esFavorita ? 'Guardada en tus paradas' : 'Quitada de tus paradas');
    } catch (e) { toast(e.message); }
  });

  const lista = h('div');
  const actualizado = h('div', { class: 'actualizado' });
  const avisos = h('div');
  const punto = { valor: ficha.idParada, nombre: ficha.nombre, lat: ficha.latitud, lon: ficha.longitud };

  pintar(
    h('div', { class: 'cabecera' },
      insigniaModo(principal(modos)),
      h('div', { class: 'crece' }, h('h2', {}, ficha.nombre),
        h('div', { class: 'sub' }, modos.map((m) => NOMBRE_MODO[m]).join(' · '), ficha.codigo ? ` · Parada ${ficha.codigo}` : '', ficha.accesiblePmr ? ' · ♿' : '')),
      estrella),
    h('div', { class: 'lineas' }, lineas.map((l) => chipLinea(l, () => abrir('linea', { id: l.idLinea })))),
    h('div', { class: 'botones' },
      h('button', { class: 'btn primario pequeno', onclick: () => abrir('planificador', { hasta: punto, desde: yo ? miUbicacion() : null, buscar: !!yo }) }, icono('ruta'), 'Cómo llegar'),
      h('button', { class: 'btn pequeno', onclick: () => abrir('planificador', { desde: punto }) }, 'Salir desde aquí')),
    avisos,
    h('h3', {}, 'Próximas salidas'),
    lista,
    actualizado,
  );

  const pintarPanel = (p) => {
    avisos.replaceChildren(...p.avisos.map(avisoCaja));
    lista.replaceChildren(...(p.llegadas.length ? p.llegadas.map(filaLlegada)
      : [h('div', { class: 'vacio' }, 'No hay salidas en las próximas horas.')]));
    actualizado.textContent = `Actualizado a las ${new Date().toLocaleTimeString('es-ES')} · se refresca solo`;
  };
  pintarPanel(panel);
  const t = setInterval(async () => {
    try { pintarPanel(await api(`/paradas/${encodeURIComponent(id)}/llegadas`, { params: { limite: 24 } })); } catch { /* reintenta */ }
  }, 20000);
  alSalir(() => clearInterval(t));
};

function filaLlegada(l) {
  const ya = l.minutos <= 0;
  const info = [];
  if (l.fuente === 'TIEMPO_REAL') info.push(h('span', { class: 'vivo' }, 'En vivo'));
  else if (l.fuente === 'FRECUENCIA') info.push(h('span', {}, `Cada ${l.cadaMin || '?'} min · aprox.`));
  else info.push(h('span', {}, 'Programado'));
  if (l.retrasoMin > 0) info.push(h('span', { class: 'retraso' }, `+${l.retrasoMin} min`));
  if (l.estado === 'SUPRIMIDO') info.push(h('span', { class: 'retraso' }, 'Suprimido'));
  if (l.estadoLinea && l.estadoLinea !== 'NORMAL') info.push(h('span', { class: `etiqueta ${l.estadoLinea === 'GRAVE' ? 'roja' : 'naranja'}` }, l.estadoLinea === 'GRAVE' ? 'Incidencia' : 'Avisos'));
  return h('div', { class: 'llegada' + (l.estado === 'SUPRIMIDO' ? ' suprimido' : '') },
    chipLinea(l, () => abrir('linea', { id: l.idLinea })),
    h('div', { class: 'crece' },
      h('div', { class: 'destino' }, l.destino),
      h('div', { class: 'info' }, info, h('span', {}, `${l.hora}`))),
    h('div', { class: 'min' + (ya ? ' ya' : '') },
      ya ? h('b', {}, 'Ya') : l.minutos > 59 ? h('b', {}, l.hora) : [h('b', {}, l.minutos), h('small', {}, 'min')]));
}

// ---------------------------------------------------------------- planificador
const plan = { desde: null, hasta: null, hora: '', accesible: false };
const miUbicacion = () => ({ valor: `${yo.lat.toFixed(5)},${yo.lon.toFixed(5)}`, nombre: 'Mi ubicación', lat: yo.lat, lon: yo.lon });

VISTAS.planificador = async (args = {}) => {
  if (args.desde !== undefined && args.desde !== null) plan.desde = args.desde;
  if (args.hasta !== undefined && args.hasta !== null) plan.hasta = args.hasta;
  if (!plan.desde && yo) plan.desde = miUbicacion();
  // Los argumentos solo valen la primera vez: al volver de "elegir punto" manda lo elegido
  if (pila.at(-1)?.nombre === 'planificador') pila.at(-1).args = {};
  mapa.limpiar();
  for (const [p, c] of [[plan.desde, 'desde'], [plan.hasta, 'hasta']]) if (p?.lat) mapa.marcar(p.lon, p.lat, c);

  const campo = (clave, texto) => h('button', { class: `punto ${clave}`, onclick: () => abrir('elegirPunto', { campo: clave }) },
    plan[clave] ? h('span', {}, plan[clave].nombre) : h('span', { class: 'vacio-txt' }, texto));
  const hora = h('input', { type: 'time', value: plan.hora, 'aria-label': 'Hora de salida', onchange: (e) => { plan.hora = e.target.value; buscar(); } });
  const accesible = h('input', { type: 'checkbox', onchange: (e) => { plan.accesible = e.target.checked; buscar(); } });
  accesible.checked = plan.accesible;
  const resultado = h('div');

  pintar(
    h('div', { class: 'cabecera' }, h('h2', { class: 'crece' }, 'Cómo llegar'),
      h('button', { class: 'icono-btn', 'aria-label': 'Intercambiar origen y destino', onclick: () => { [plan.desde, plan.hasta] = [plan.hasta, plan.desde]; abrir('planificador', {}, { reemplazar: true }); } }, icono('cambiar'))),
    h('div', { class: 'puntos' }, campo('desde', 'Origen'), campo('hasta', '¿A dónde vas?')),
    h('div', { class: 'opciones' },
      h('label', { class: 'interruptor' }, 'Salir a las ', hora),
      plan.hora ? h('button', { class: 'btn pequeno', onclick: () => { plan.hora = ''; hora.value = ''; buscar(); } }, 'Ahora') : null,
      h('label', { class: 'interruptor' }, accesible, '♿ Accesible')),
    resultado,
  );
  fijarAltura('media');

  async function buscar() {
    if (!plan.desde || !plan.hasta) {
      resultado.replaceChildren(h('div', { class: 'vacio' }, 'Elige origen y destino. También puedes tocar una parada en el mapa.'));
      return;
    }
    resultado.replaceChildren(cargando('Buscando las mejores opciones'));
    try {
      const r = await api('/viajes', { params: { desde: plan.desde.valor, hasta: plan.hasta.valor, hora: plan.hora || undefined, soloAccesible: plan.accesible || undefined } });
      pintarResultados(r);
    } catch (e) {
      resultado.replaceChildren(h('div', { class: 'vacio' }, e.message));
    }
  }

  function pintarResultados(r) {
    if (!r.itinerarios.length) {
      resultado.replaceChildren(h('div', { class: 'vacio' }, 'No hay servicio para este trayecto en las próximas horas.'));
      return;
    }
    const tarjetas = [];
    let activa = null;
    const detalle = h('div');
    const seleccionar = (it, tarjeta) => {
      activa?.classList.remove('activo');
      tarjeta.classList.add('activo');
      activa = tarjeta;
      mapa.quitarMarcadores();
      mapa.marcar(plan.desde.lon ?? it.tramos[0].desde.longitud, plan.desde.lat ?? it.tramos[0].desde.latitud, 'desde');
      const ult = it.tramos.at(-1).hasta;
      mapa.marcar(ult.longitud, ult.latitud, 'hasta');
      mapa.pintarRuta(it);
      detalle.replaceChildren(detalleItinerario(it));
    };
    for (const it of r.itinerarios) {
      const tarjeta = tarjetaItinerario(it);
      tarjeta.addEventListener('click', () => seleccionar(it, tarjeta));
      tarjetas.push(tarjeta);
    }
    poner(resultado,
      r.hayBypass ? h('div', { class: 'aviso grave' }, icono('aviso'), h('div', {}, h('b', {}, 'Modo ByPass. '), r.mensajeBypass)) : null,
      ...tarjetas,
      detalle,
      h('div', { class: 'botones' }, h('button', { class: 'btn pequeno', onclick: guardarRuta }, icono('estrella'), 'Guardar esta ruta')),
    );
    seleccionar(r.itinerarios[0], tarjetas[0]);
  }

  async function guardarRuta() {
    const nombre = window.prompt('Nombre de la ruta (por ejemplo, Casa → Trabajo):', `${plan.desde.nombre} → ${plan.hasta.nombre}`.slice(0, 60));
    if (!nombre) return;
    try {
      await api('/favoritos/rutas', { metodo: 'POST', sesion: true, cuerpo: { nombre: nombre.slice(0, 60), desde: plan.desde.valor, hasta: plan.hasta.valor, horaHabitual: plan.hora || null, soloAccesible: plan.accesible } });
      toast('Ruta guardada. Te diremos si hay problemas.');
    } catch (e) { toast(e.message); }
  }

  if (args.buscar || (plan.desde && plan.hasta)) buscar();
  else resultado.replaceChildren(h('div', { class: 'vacio' }, 'Elige origen y destino. También puedes tocar una parada en el mapa.'));
};

const ETIQUETA = {
  RECOMENDADA: ['verde', 'Recomendada'], BYPASS: ['azul', 'ByPass'], MAS_RAPIDA: ['', 'Más rápida'],
  MENOS_TRANSBORDOS: ['', 'Menos transbordos'], AFECTADA_INCIDENCIA: ['roja', 'Afectada'], A_PIE: ['', 'Andando'],
};

function tarjetaItinerario(it) {
  const salirEn = it.salirEnMin ?? minutosHasta(it.salida);
  const cadena = [];
  it.tramos.forEach((t, i) => {
    if (i > 0) cadena.push(icono('flecha'));
    if (t.tipo === 'A_PIE') cadena.push(h('span', { style: { display: 'inline-flex', 'align-items': 'center', color: '#475569' } }, icono('pie'), t.duracionMin > 0 ? `${t.duracionMin}` : ''));
    else cadena.push(chipLinea(t));
  });
  const afectada = it.etiquetas.includes('AFECTADA_INCIDENCIA');
  return h('button', { class: 'itinerario' + (afectada ? ' afectado' : '') },
    h('div', { class: 'arriba' },
      h('span', { class: 'horas' }, `${it.salida} – ${it.llegada}`),
      h('span', { class: 'dur' }, `${it.duracionMin} min`)),
    h('div', { class: 'cadena' }, cadena),
    h('div', { class: 'pie' },
      it.etiquetas.map((e) => { const [c, t] = ETIQUETA[e] || ['', e]; return h('span', { class: `etiqueta ${c}` }, t); }),
      salirEn !== null && salirEn >= 0 && salirEn < 60 && !it.etiquetas.includes('A_PIE')
        ? h('span', { class: 'salir-en' }, salirEn <= 0 ? 'Sal ya' : `Sal en ${salirEn} min`) : null,
      it.transbordos > 0 ? h('span', {}, `${it.transbordos} transbordo${it.transbordos > 1 ? 's' : ''}`) : null,
      h('span', {}, `${it.minutosAndando} min andando`),
      it.fiabilidad !== 'ALTA' ? h('span', {}, it.fiabilidad === 'BAJA' ? '· Poco fiable' : '· Horario aproximado') : null));
}

function detalleItinerario(it) {
  const filas = [];
  it.tramos.forEach((t) => {
    const color = t.tipo === 'A_PIE' ? '#94a3b8' : (t.color || COLOR_MODO[t.modo]);
    if (t.tipo === 'A_PIE') {
      filas.push(h('div', { class: 'tramo pie', style: { '--color': color } },
        h('div', { class: 'hora' }, t.salida), h('div', { class: 'eje' }, h('i')),
        h('div', { class: 'cuerpo' }, h('div', { class: 'lugar' }, t.desde.nombre),
          h('div', { class: 'que' }, icono('pie'), `Andar ${t.duracionMin} min${t.metros ? ` (${t.metros} m)` : ''}`))));
    } else {
      filas.push(h('div', { class: 'tramo', style: { '--color': color } },
        h('div', { class: 'hora' }, t.salida), h('div', { class: 'eje' }, h('i')),
        h('div', { class: 'cuerpo' }, h('div', { class: 'lugar' }, t.desde.nombre),
          h('div', { class: 'que' }, chipLinea(t, () => abrir('linea', { id: t.idLinea })), `dirección ${t.direccion}`),
          h('div', { class: 'que' },
            `${t.numParadas} parada${t.numParadas === 1 ? '' : 's'} · ${t.duracionMin} min`,
            t.esperaMin > 0 ? ` · espera ${t.esperaMin} min` : '',
            t.fuente === 'TIEMPO_REAL' ? h('span', { class: 'vivo' }, 'En vivo') : t.fuente === 'FRECUENCIA' ? ' · aprox.' : '',
            t.retrasoMin > 0 ? h('span', { class: 'retraso' }, `+${t.retrasoMin} min`) : ''),
          t.estadoLinea && t.estadoLinea !== 'NORMAL' ? h('div', { class: `aviso ${t.estadoLinea}` }, icono('aviso'), `Avisos en la línea ${t.linea}`) : null)));
    }
  });
  const ult = it.tramos.at(-1);
  filas.push(h('div', { class: 'tramo final' }, h('div', { class: 'hora' }, it.llegada), h('div', { class: 'eje' }, h('i')),
    h('div', { class: 'cuerpo' }, h('div', { class: 'lugar' }, ult.hasta.nombre))));
  return h('div', { class: 'tramos' }, h('h3', {}, 'Paso a paso'), filas);
}

// ---------------------------------------------------------------- elegir origen/destino
VISTAS.elegirPunto = ({ campo }) => {
  fijarAltura('media');
  const elegir = (p) => {
    plan[campo] = p;
    history.back();
  };
  modoElegir = async ({ parada, lngLat }) => {
    if (parada) {
      try {
        const f = await api(`/paradas/${encodeURIComponent(parada)}`);
        elegir({ valor: f.idParada, nombre: f.nombre, lat: f.latitud, lon: f.longitud });
      } catch (e) { toast(e.message); }
    } else if (lngLat) {
      elegir({ valor: `${lngLat.lat.toFixed(5)},${lngLat.lng.toFixed(5)}`, nombre: 'Punto en el mapa', lat: lngLat.lat, lon: lngLat.lng });
    }
  };
  const entrada = h('input', { type: 'search', placeholder: campo === 'desde' ? 'Origen: parada o estación' : 'Destino: parada o estación', autocomplete: 'off',
    style: { width: '100%', height: '46px', padding: '0 14px', border: '1px solid #e2e8f0', 'border-radius': '12px', 'font-size': '16px', outline: '0' } });
  const lista = h('div');
  let t = null;
  entrada.addEventListener('input', () => {
    clearTimeout(t);
    t = setTimeout(async () => {
      const q = entrada.value.trim();
      if (q.length < 2) { lista.replaceChildren(); return; }
      try {
        const r = await api('/buscar', { params: { q, limite: 10 } });
        lista.replaceChildren(...r.paradas.map((s) => filaSitio(s, () => elegir({ valor: s.idParada, nombre: s.nombre, lat: s.latitud, lon: s.longitud }))));
      } catch (e) { toast(e.message); }
    }, 220);
  });
  pintar(
    h('h2', {}, campo === 'desde' ? '¿Desde dónde?' : '¿A dónde?'),
    h('div', { style: { margin: '10px 0' } }, entrada),
    h('button', { class: 'fila', onclick: async () => { const p = await ubicarme({ centrar: false }); if (p) elegir(miUbicacion()); } },
      icono('yo'), h('div', { class: 'crece' }, h('div', { class: 'titulo' }, 'Mi ubicación'))),
    h('div', { class: 'fila' }, icono('mapa'), h('div', { class: 'crece' }, h('div', { class: 'titulo' }, 'Toca el mapa'), h('div', { class: 'detalle' }, 'Una parada o cualquier punto'))),
    lista,
  );
  if (!esEscritorio()) entrada.focus({ preventScroll: true });
};

// ---------------------------------------------------------------- línea
VISTAS.linea = async ({ id, pestana = 'recorrido' }) => {
  mapa.limpiar();
  fijarAltura(pestana === 'chat' ? 'alta' : 'media');
  pintar(cargando());
  let d;
  try { d = await api(`/lineas/${encodeURIComponent(id)}`); } catch (e) { pintar(h('div', { class: 'vacio' }, e.message)); return; }
  mapa.pintarLinea(d);
  const L = d.linea;
  const color = L.color || COLOR_MODO[L.modo];
  const cuerpo = h('div');
  const botonesPestana = {
    recorrido: h('button', { onclick: () => cambiar('recorrido') }, 'Recorrido'),
    chat: h('button', { onclick: () => cambiar('chat') }, 'Chat de la línea'),
  };
  pintar(
    h('div', { class: 'cabecera' }, chipLinea(L),
      h('div', { class: 'crece' }, h('h2', {}, L.nombre || `${NOMBRE_MODO[L.modo]} ${L.codigo}`), h('div', { class: 'sub' }, NOMBRE_MODO[L.modo]))),
    d.avisos.map(avisoCaja),
    puntualidadCaja(d.puntualidad),
    h('div', { class: 'pestanas' }, Object.values(botonesPestana)),
    cuerpo,
  );
  let cerrarChat = null;
  function cambiar(p) {
    for (const [k, b] of Object.entries(botonesPestana)) b.classList.toggle('activa', k === p);
    cerrarChat?.();
    cerrarChat = null;
    if (p === 'recorrido') {
      fijarAltura('media');
      cuerpo.replaceChildren(vistaRecorrido(d, color));
    } else {
      fijarAltura('alta');
      cerrarChat = vistaChat(id, cuerpo);
    }
  }
  alSalir(() => cerrarChat?.());
  cambiar(pestana);
};

function vistaRecorrido(d, color) {
  if (!d.recorridos.length) return h('div', { class: 'vacio' }, 'Hoy no circula.');
  const caja = h('div');
  const mostrar = (r) => {
    caja.replaceChildren(h('ul', { class: 'paradas-linea', style: { '--color': color } },
      r.paradas.map((p) => h('li', {}, h('button', { onclick: () => abrir('parada', { id: p.idParada }) }, p.nombre)))));
  };
  const selector = d.recorridos.length > 1
    ? h('div', { class: 'opciones' }, d.recorridos.map((r, i) => {
      const b = h('button', { class: 'btn pequeno' + (i === 0 ? ' primario' : ''), onclick: () => {
        selector.querySelectorAll('.btn').forEach((x) => x.classList.remove('primario'));
        b.classList.add('primario');
        mostrar(r);
      } }, `→ ${r.destino}`);
      return b;
    }))
    : null;
  mostrar(d.recorridos[0]);
  return h('div', {}, selector, caja);
}

function vistaChat(idLinea, cuerpo) {
  const lista = h('div', { class: 'chat' });
  const propios = new Set();
  const vistos = new Map();
  const texto = h('textarea', { rows: 1, maxlength: 280, placeholder: 'Cuenta qué pasa en la línea…', 'aria-label': 'Mensaje' });
  const enviar = h('button', { class: 'btn primario', 'aria-label': 'Enviar' }, icono('enviar'));
  const resumen = h('div', { class: 'sub', style: { margin: '8px 0 0' } });
  cuerpo.replaceChildren(resumen, lista, h('div', { class: 'escribir' }, texto, enviar));

  const nodoMensaje = (m) => {
    const propio = m.propio || propios.has(m.id);
    const meta = h('div', { class: 'meta' }, m.parada ? `${m.parada} · ` : '', haceTexto(m.creadoEn));
    if (propio) {
      meta.append(h('button', { onclick: async () => {
        try { await api(`/chat/mensajes/${m.id}`, { metodo: 'DELETE', sesion: true }); quitar(m.id); } catch (e) { toast(e.message); }
      } }, 'Borrar'));
    } else {
      meta.append(h('button', { onclick: () => {
        meta.replaceChildren('Denunciar por: ', ...[['SPAM', 'spam'], ['OFENSIVO', 'ofensivo'], ['FALSO', 'falso'], ['DATOS_PERSONALES', 'datos personales']].map(([v, t]) =>
          h('button', { onclick: async () => {
            try { await api(`/chat/mensajes/${m.id}/denunciar`, { metodo: 'POST', sesion: true, cuerpo: { motivo: v } }); toast('Gracias. Lo revisaremos.'); meta.replaceChildren('Denunciado'); } catch (e) { toast(e.message); }
          } }, t)));
      } }, 'Denunciar'));
    }
    return h('div', { class: 'msg' + (propio ? ' propio' : '') },
      h('div', { class: 'quien' }, m.autor, m.nivelAutor !== 'VIAJERO' ? h('span', { class: `nivel ${m.nivelAutor}` }, NIVEL[m.nivelAutor] || m.nivelAutor) : null,
        m.linea ? h('span', { class: 'sub' }, `· ${m.linea}`) : null),
      h('div', { class: 'texto' }, m.texto),
      meta);
  };
  // Como en cualquier chat: se abre abajo, en lo último, y baja solo si ya estabas abajo
  const cercaDelFinal = () => contenido.scrollHeight - contenido.scrollTop - contenido.clientHeight < 120;
  const alFinal = () => requestAnimationFrame(() => { contenido.scrollTop = contenido.scrollHeight; });
  const anadir = (m, alPrincipio) => {
    if (vistos.has(m.id)) return;
    const bajar = alPrincipio && cercaDelFinal();
    const n = nodoMensaje(m);
    vistos.set(m.id, n);
    if (alPrincipio) lista.prepend(n); else lista.append(n);
    lista.querySelector('.vacio')?.remove();
    if (bajar) alFinal();
  };
  const quitar = (idMsg) => { vistos.get(idMsg)?.remove(); vistos.delete(idMsg); };

  api(`/lineas/${encodeURIComponent(idLinea)}/chat`, { params: { limite: 50 } }).then((c) => {
    resumen.textContent = `${c.mensajesUltimaHora} mensajes en la última hora · ${c.conectados} conectados ahora · los mensajes duran 6 h`;
    if (!c.mensajes.length) lista.append(h('div', { class: 'vacio' }, 'Nadie ha escrito todavía. Si ves algo raro en la línea, cuéntalo.'));
    c.mensajes.forEach((m) => anadir(m, false));
    alFinal();
  }).catch((e) => toast(e.message));

  const fuente = new EventSource(`/api/v1/lineas/${encodeURIComponent(idLinea)}/chat/en-vivo`);
  fuente.addEventListener('mensaje', (e) => anadir(JSON.parse(e.data), true));
  fuente.addEventListener('oculto', (e) => quitar(JSON.parse(e.data).id));

  const mandar = async () => {
    const t = texto.value.trim();
    if (t.length < 3) return;
    enviar.disabled = true;
    try {
      const m = await api(`/lineas/${encodeURIComponent(idLinea)}/chat`, { metodo: 'POST', sesion: true, cuerpo: { texto: t } });
      propios.add(m.id);
      quitar(m.id);
      anadir(m, true);
      alFinal();
      texto.value = '';
    } catch (e) { toast(e.message); } finally { enviar.disabled = false; }
  };
  enviar.addEventListener('click', mandar);
  texto.addEventListener('keydown', (e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); mandar(); } });
  return () => fuente.close();
}

const NIVEL = { OFICIAL: 'Oficial', MODERADOR: 'Moderador', MUY_FIABLE: 'Muy fiable', FIABLE: 'Fiable' };
function haceTexto(iso) {
  const min = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 60000));
  if (min < 1) return 'ahora';
  if (min < 60) return `hace ${min} min`;
  return `hace ${Math.floor(min / 60)} h`;
}

// ================================================================== arranque

fijarAltura('media');
history.replaceState({ n: 1 }, '');
pila.push({ nombre: 'inicio', args: {} });
VISTAS.inicio();
if (navigator.permissions?.query) {
  navigator.permissions.query({ name: 'geolocation' }).then((p) => {
    if (p.state === 'granted') ubicarme({ centrar: true }).then((u) => { if (u && pila.at(-1)?.nombre === 'inicio') VISTAS.inicio(); });
  }).catch(() => {});
}
