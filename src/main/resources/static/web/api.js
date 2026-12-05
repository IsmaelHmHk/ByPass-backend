// Cliente de la API de ByPass. Abre sola una sesión anónima cuando hace falta
// (para escribir en el chat o guardar favoritos) y la renueva con la cookie de refresco.

const BASE = '/api/v1';
const CLAVE_TOKEN = 'bypass.token';

let token = localStorage.getItem(CLAVE_TOKEN);
let renovando = null;

export class ErrorApi extends Error {
  constructor(status, mensaje) {
    super(mensaje);
    this.status = status;
  }
}

async function guardarSesion(resp) {
  if (!resp.ok) throw new ErrorApi(resp.status, 'No se pudo abrir sesión');
  const datos = await resp.json();
  token = datos.accessToken;
  localStorage.setItem(CLAVE_TOKEN, token);
  return datos;
}

/** Renueva el token con la cookie; si no hay, abre una sesión anónima nueva. */
async function renovarSesion() {
  if (!renovando) {
    renovando = (async () => {
      // Solo se intenta renovar si ya hubo sesión (si no, no hay cookie y daría 400)
      if (token) {
        const r = await fetch(`${BASE}/auth/refresh`, { method: 'POST', credentials: 'same-origin' });
        if (r.ok) return guardarSesion(r);
      }
      return guardarSesion(await fetch(`${BASE}/auth/anonimo`, { method: 'POST', credentials: 'same-origin' }));
    })().finally(() => { renovando = null; });
  }
  return renovando;
}

/**
 * @param {string} ruta    p. ej. '/paradas/x/llegadas'
 * @param {object} opts    { metodo, cuerpo, sesion: true si necesita usuario, params }
 */
export async function api(ruta, opts = {}) {
  const { metodo = 'GET', cuerpo, sesion = false, params } = opts;
  if (sesion && !token) await renovarSesion();
  let url = BASE + ruta;
  if (params) {
    const q = new URLSearchParams();
    for (const [k, v] of Object.entries(params)) if (v !== undefined && v !== null && v !== '') q.set(k, v);
    const s = q.toString();
    if (s) url += (url.includes('?') ? '&' : '?') + s;
  }
  const hacer = () => fetch(url, {
    method: metodo,
    credentials: 'same-origin',
    headers: {
      ...(cuerpo !== undefined ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: cuerpo !== undefined ? JSON.stringify(cuerpo) : undefined,
  });

  let r = await hacer();
  if (r.status === 401 && (sesion || token)) {
    await renovarSesion();
    r = await hacer();
  }
  if (r.status === 204) return null;
  const tipo = r.headers.get('content-type') || '';
  const datos = tipo.includes('json') ? await r.json() : null;
  if (!r.ok) throw new ErrorApi(r.status, (datos && (datos.error || datos.mensaje)) || `Error ${r.status}`);
  return datos;
}

export const haySesion = () => !!token;
