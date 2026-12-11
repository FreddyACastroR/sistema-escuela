// App Escolar · Tutores
// Cliente web tipo móvil del API Backend Escolar. Sin frameworks: HTML + JavaScript.
//
// Comunicaciones que hace esta app (todas contra el API Backend, nunca directo a Moodle):
//   - Peticiones REST síncronas con fetch():  /api/auth, /api/hijos, /api/mensajes, /api/alertas
//   - Canal en tiempo real (Server-Sent Events): /api/alertas/stream  -> el servidor avisa cuando hay una alerta
//
// Seguridad en el cliente:
//   - El token JWT se guarda en sessionStorage (se borra al cerrar la pestaña) y viaja en el
//     encabezado Authorization: Bearer ...
//   - Todo dato que viene del servidor se escribe con textContent (nunca innerHTML), así un texto
//     malicioso no puede ejecutarse como código en la página.

'use strict';

const CLAVE_SESION = 'escuela.sesion';

const estado = {
  sesion: null,        // { token, nombre, rol, expiraEn }
  hijos: [],
  hijoActual: null,
  progreso: null,
  alertas: [],
  pestana: 'progreso',
  canal: null,         // AbortController del canal en tiempo real
};

// ------------------------------------------------------------------ utilidades

const $ = (selector) => document.querySelector(selector);

/** Crea un elemento. Los hijos de tipo texto se agregan como texto plano (seguro). */
function el(etiqueta, atributos = {}, ...hijos) {
  const nodo = document.createElement(etiqueta);
  for (const [nombre, valor] of Object.entries(atributos)) {
    if (valor === null || valor === undefined || valor === false) continue;
    if (nombre === 'class') nodo.className = valor;
    else if (nombre.startsWith('on')) nodo.addEventListener(nombre.slice(2), valor);
    else if (nombre === 'disabled' || nombre === 'hidden') nodo[nombre] = Boolean(valor);
    else nodo.setAttribute(nombre, valor);
  }
  for (const hijo of hijos.flat()) {
    if (hijo === null || hijo === undefined || hijo === false) continue;
    nodo.append(hijo instanceof Node ? hijo : document.createTextNode(String(hijo)));
  }
  return nodo;
}

function vaciar(nodo) {
  while (nodo.firstChild) nodo.removeChild(nodo.firstChild);
  return nodo;
}

const formatoFecha = new Intl.DateTimeFormat('es-MX', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });
const formatoDia = new Intl.DateTimeFormat('es-MX', { weekday: 'short', day: 'numeric', month: 'short' });

function fecha(iso, soloDia = false) {
  if (!iso) return 'sin fecha';
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? 'sin fecha' : (soloDia ? formatoDia : formatoFecha).format(d);
}

function numero(valor) {
  return Number.isInteger(valor) ? String(valor) : valor.toFixed(1);
}

// ------------------------------------------------------------------ API

/** Llama al API Backend. Lanza Error con un mensaje listo para mostrar. */
async function api(ruta, opciones = {}) {
  const encabezados = { Accept: 'application/json' };
  if (opciones.body) encabezados['Content-Type'] = 'application/json';
  if (estado.sesion) encabezados.Authorization = 'Bearer ' + estado.sesion.token;

  let respuesta;
  try {
    respuesta = await fetch('/api' + ruta, { ...opciones, headers: encabezados });
  } catch (e) {
    throw new Error('No hay conexión con el servidor. Revisa tu red e intenta de nuevo.');
  }

  let datos = null;
  const texto = await respuesta.text();
  if (texto) {
    try { datos = JSON.parse(texto); } catch (e) { datos = null; }
  }

  if (respuesta.status === 401 && estado.sesion) {
    cerrarSesion('Tu sesión terminó. Vuelve a entrar.');
    throw new Error('Tu sesión terminó.');
  }
  if (!respuesta.ok) {
    const porCodigo = {
      403: 'No tienes permiso para hacer esto.',
      404: 'No se encontró lo que buscas.',
      502: 'Moodle no está disponible en este momento.',
    };
    throw new Error((datos && datos.error) || porCodigo[respuesta.status] || 'Ocurrió un error (' + respuesta.status + ').');
  }
  return datos;
}

// ------------------------------------------------------------------ sesión

function mostrarVista(nombre) {
  for (const vista of ['login', 'tutor', 'direccion']) {
    $('#vista-' + vista).hidden = vista !== nombre;
  }
}

async function iniciarSesion(evento) {
  evento.preventDefault();
  const boton = $('#btn-login');
  const error = $('#login-error');
  error.hidden = true;
  boton.disabled = true;
  boton.textContent = 'Entrando…';
  try {
    estado.sesion = null;
    const sesion = await api('/auth/login', {
      method: 'POST',
      body: JSON.stringify({ correo: $('#correo').value, clave: $('#clave').value }),
    });
    estado.sesion = sesion;
    sessionStorage.setItem(CLAVE_SESION, JSON.stringify(sesion));
    $('#clave').value = '';
    await entrar();
  } catch (e) {
    error.textContent = e.message;
    error.hidden = false;
  } finally {
    boton.disabled = false;
    boton.textContent = 'Entrar';
  }
}

function cerrarSesion(motivo) {
  if (estado.canal) estado.canal.abort();
  estado.canal = null;
  estado.sesion = null;
  estado.hijos = [];
  estado.hijoActual = null;
  estado.progreso = null;
  estado.alertas = [];
  sessionStorage.removeItem(CLAVE_SESION);
  vaciar($('#avisos')); // los avisos emergentes de esta sesión no deben verse en la siguiente
  mostrarVista('login');
  const error = $('#login-error');
  error.hidden = !motivo;
  if (motivo) error.textContent = motivo;
}

async function entrar() {
  if (estado.sesion.rol === 'direccion') {
    $('#direccion-nombre').textContent = estado.sesion.nombre;
    mostrarVista('direccion');
    await cargarCapturas();
    return;
  }
  $('#tutor-nombre').textContent = estado.sesion.nombre;
  mostrarVista('tutor');
  mostrarPestana('progreso');
  estado.hijos = await api('/hijos');
  pintarHijos();
  if (estado.hijos.length > 0) {
    await elegirHijo(estado.hijos[0]);
  } else {
    vaciar($('#pestana-progreso')).append(el('p', { class: 'vacio' }, 'No tienes alumnos registrados.'));
  }
  await cargarAlertas();
  await cargarMensajes();
  escucharAlertas();
}

// ------------------------------------------------------------------ hijos y progreso

function pintarHijos() {
  const barra = vaciar($('#hijos'));
  for (const hijo of estado.hijos) {
    barra.append(el('button', {
      type: 'button',
      class: estado.hijoActual && estado.hijoActual.id === hijo.id ? 'activo' : '',
      onclick: () => elegirHijo(hijo),
    }, hijo.nombre.split(' ')[0]));
  }
  barra.hidden = estado.hijos.length < 2;
}

async function elegirHijo(hijo) {
  estado.hijoActual = hijo;
  estado.progreso = null;
  pintarHijos();
  await cargarProgreso();
}

async function cargarProgreso() {
  const contenedor = vaciar($('#pestana-progreso'));
  contenedor.append(el('p', { class: 'vacio' }, 'Consultando Moodle…'));
  const hijo = estado.hijoActual;
  try {
    const progreso = await api('/hijos/' + hijo.id + '/progreso');
    if (estado.hijoActual !== hijo) return; // el tutor cambió de hijo mientras cargaba
    estado.progreso = progreso;
    pintarProgreso();
    llenarFormularioDeMensaje();
  } catch (e) {
    vaciar(contenedor).append(
      el('p', { class: 'error' }, e.message),
      el('button', { class: 'boton', type: 'button', onclick: cargarProgreso }, 'Reintentar'));
  }
}

function pintarProgreso() {
  const contenedor = vaciar($('#pestana-progreso'));
  const { alumno, materias } = estado.progreso;

  contenedor.append(el('p', { class: 'nota' }, alumno.nombre + ' · matrícula ' + (alumno.matricula || 's/n')));

  if (materias.length === 0) {
    contenedor.append(el('p', { class: 'vacio' }, 'El alumno no está inscrito en ninguna materia.'));
    return;
  }

  for (const materia of materias) {
    const promedio = materia.promedio === null || materia.promedio === undefined
      ? el('span', { class: 'promedio vacio' }, 'Sin calificar')
      : el('span', { class: 'promedio' + (materia.promedio < 70 ? ' bajo' : ''), title: 'Promedio de la materia (0 a 100)' },
          numero(materia.promedio));

    const tareas = el('ul', { class: 'tareas' });
    for (const tarea of materia.tareas) {
      tareas.append(pintarTarea(tarea));
    }
    if (materia.tareas.length === 0) {
      tareas.append(el('li', {}, el('span', { class: 'tarea-fecha' }, 'Sin tareas por ahora.')));
    }

    contenedor.append(el('article', { class: 'tarjeta' },
      el('div', { class: 'materia-cabecera' },
        el('div', {},
          el('h2', {}, materia.nombre),
          el('small', {}, materia.profesores.map((p) => p.nombre).join(', ') || 'Sin profesor asignado')),
        promedio),
      tareas));
  }

  contenedor.append(el('p', { class: 'nota' }, 'Datos consultados a Moodle: ' + fecha(estado.progreso.consultadoEn)));
}

function pintarTarea(tarea) {
  const etiquetas = el('div', { class: 'etiquetas' });

  if (tarea.entregada) {
    etiquetas.append(el('span', { class: 'etiqueta ok' }, 'Entregada ' + fecha(tarea.fechaEntrega, true)));
  } else {
    const vencida = tarea.fechaLimite && new Date(tarea.fechaLimite) < new Date();
    etiquetas.append(el('span', { class: 'etiqueta ' + (vencida ? 'falta' : 'espera') }, vencida ? 'No entregada' : 'Pendiente'));
  }

  if (tarea.calificacion !== null && tarea.calificacion !== undefined) {
    etiquetas.append(el('span', { class: 'etiqueta azul' },
      'Calificación ' + numero(tarea.calificacion) + ' / ' + numero(tarea.puntosMaximos)));
  } else if (tarea.entregada) {
    etiquetas.append(el('span', { class: 'etiqueta' }, 'Sin calificar'));
  }

  if (tarea.requiereAval) {
    if (tarea.aval) {
      etiquetas.append(el('span', { class: 'etiqueta ok' }, '✔ Avalada ' + fecha(tarea.aval.fecha, true)));
    } else if (tarea.entregada) {
      etiquetas.append(el('button', {
        type: 'button', class: 'boton chico', onclick: (ev) => avalar(tarea, ev.currentTarget),
      }, 'Avalar entrega'));
    } else {
      etiquetas.append(el('span', { class: 'etiqueta espera' }, 'Requiere tu aval al entregarse'));
    }
  }

  return el('li', {},
    el('div', { class: 'tarea-nombre' }, tarea.nombre),
    el('div', { class: 'tarea-fecha' }, 'Fecha límite: ' + fecha(tarea.fechaLimite)),
    etiquetas);
}

async function avalar(tarea, boton) {
  if (!window.confirm('¿Confirmas que revisaste y avalas la entrega de "' + tarea.nombre + '"?')) return;
  boton.disabled = true;
  boton.textContent = 'Avalando…';
  try {
    const aval = await api('/hijos/' + estado.hijoActual.id + '/tareas/' + tarea.id + '/aval', { method: 'POST' });
    tarea.aval = aval;
    pintarProgreso();
    avisar('Entrega avalada', 'El profesor verá tu aval en Moodle.');
  } catch (e) {
    boton.disabled = false;
    boton.textContent = 'Avalar entrega';
    avisar('No se pudo avalar', e.message);
  }
}

// ------------------------------------------------------------------ mensajes

function llenarFormularioDeMensaje() {
  const materia = vaciar($('#msg-materia'));
  const materias = estado.progreso ? estado.progreso.materias.filter((m) => m.profesores.length > 0) : [];
  for (const m of materias) {
    materia.append(el('option', { value: m.id }, m.nombre));
  }
  llenarProfesores();
}

function llenarProfesores() {
  const profesor = vaciar($('#msg-profesor'));
  const materiaId = Number($('#msg-materia').value);
  const materia = estado.progreso && estado.progreso.materias.find((m) => m.id === materiaId);
  for (const p of materia ? materia.profesores : []) {
    profesor.append(el('option', { value: p.id }, p.nombre));
  }
}

async function enviarMensaje(evento) {
  evento.preventDefault();
  const boton = $('#btn-enviar');
  const aviso = $('#msg-aviso');
  aviso.hidden = true;
  boton.disabled = true;
  boton.textContent = 'Enviando…';
  try {
    await api('/mensajes', {
      method: 'POST',
      body: JSON.stringify({
        alumnoId: estado.hijoActual.id,
        materiaId: Number($('#msg-materia').value),
        profesorId: Number($('#msg-profesor').value),
        texto: $('#msg-texto').value,
      }),
    });
    $('#msg-texto').value = '';
    aviso.className = 'aviso';
    aviso.textContent = 'Mensaje entregado en la bandeja de Moodle del profesor.';
    aviso.hidden = false;
    await cargarMensajes();
  } catch (e) {
    aviso.className = 'aviso mal';
    aviso.textContent = e.message;
    aviso.hidden = false;
  } finally {
    boton.disabled = false;
    boton.textContent = 'Enviar';
  }
}

async function cargarMensajes() {
  const lista = vaciar($('#lista-mensajes'));
  try {
    const mensajes = await api('/mensajes');
    if (mensajes.length === 0) {
      lista.append(el('p', { class: 'vacio' }, 'Aún no has enviado mensajes.'));
      return;
    }
    for (const m of mensajes) {
      lista.append(el('article', { class: 'tarjeta' },
        el('div', { class: 'mensaje-para' }, 'Para: ' + m.profesor),
        el('div', { class: 'mensaje-meta' }, m.materia + ' · ' + m.alumno + ' · ' + fecha(m.enviadoEn)),
        el('p', { class: 'mensaje-texto' }, m.texto)));
    }
  } catch (e) {
    lista.append(el('p', { class: 'error' }, e.message));
  }
}

// ------------------------------------------------------------------ alertas

async function cargarAlertas() {
  try {
    estado.alertas = await api('/alertas');
  } catch (e) {
    estado.alertas = [];
  }
  pintarAlertas();
}

function pintarAlertas() {
  const lista = vaciar($('#lista-alertas'));
  const sinLeer = estado.alertas.filter((a) => !a.leida).length;
  const contador = $('#contador-alertas');
  contador.textContent = String(sinLeer);
  contador.hidden = sinLeer === 0;

  if (estado.alertas.length === 0) {
    lista.append(el('p', { class: 'vacio' }, 'Sin alertas. Aquí te avisaremos si baja el rendimiento de tus hijos.'));
    return;
  }
  for (const alerta of estado.alertas) {
    lista.append(el('article', { class: 'tarjeta alerta ' + alerta.tipo + (alerta.leida ? ' leida' : '') },
      el('strong', {}, alerta.tipo === 'BAJA' ? 'Bajó su calificación' : 'Calificación reprobatoria'),
      el('p', {}, alerta.mensaje),
      el('div', { class: 'alerta-pie' },
        el('small', {}, fecha(alerta.creadaEn)),
        alerta.leida ? null : el('button', {
          type: 'button', class: 'boton chico', onclick: () => marcarLeida(alerta),
        }, 'Marcar como leída'))));
  }
}

async function marcarLeida(alerta) {
  try {
    await api('/alertas/' + alerta.id + '/leida', { method: 'POST' });
    alerta.leida = true;
    pintarAlertas();
  } catch (e) {
    avisar('No se pudo actualizar', e.message);
  }
}

/**
 * Canal en tiempo real (Server-Sent Events).
 * Se usa fetch() con lectura por partes en lugar de EventSource porque EventSource no permite
 * mandar el encabezado Authorization, y el token no debe viajar en la URL.
 * Si la conexión se cae, se vuelve a abrir sola después de unos segundos.
 */
async function escucharAlertas() {
  if (estado.canal) estado.canal.abort();
  const control = new AbortController();
  estado.canal = control;
  const indicador = $('#estado-canal');

  while (!control.signal.aborted && estado.sesion) {
    try {
      const respuesta = await fetch('/api/alertas/stream', {
        headers: { Accept: 'text/event-stream', Authorization: 'Bearer ' + estado.sesion.token },
        signal: control.signal,
        cache: 'no-store',
      });
      if (respuesta.status === 401) { cerrarSesion('Tu sesión terminó. Vuelve a entrar.'); return; }
      if (!respuesta.ok || !respuesta.body) throw new Error('canal no disponible');

      indicador.textContent = '● alertas en tiempo real';
      indicador.classList.add('en-linea');

      const lector = respuesta.body.getReader();
      const decodificador = new TextDecoder();
      let pendiente = '';
      for (;;) {
        const { value, done } = await lector.read();
        if (done) break;
        pendiente += decodificador.decode(value, { stream: true }).replace(/\r\n/g, '\n');
        let corte;
        // Cada evento termina con una línea en blanco.
        while ((corte = pendiente.indexOf('\n\n')) >= 0) {
          const bloque = pendiente.slice(0, corte);
          pendiente = pendiente.slice(corte + 2);
          const datos = bloque.split('\n')
            .filter((linea) => linea.startsWith('data:'))
            .map((linea) => linea.slice(5).trim())
            .join('\n');
          if (datos) alLlegarEvento(datos);
        }
      }
    } catch (e) {
      if (control.signal.aborted) return;
    }
    indicador.textContent = '● reconectando…';
    indicador.classList.remove('en-linea');
    await new Promise((resolver) => setTimeout(resolver, 4000));
    if (!control.signal.aborted && estado.sesion) await cargarAlertas(); // por si llegó algo mientras no había conexión
  }
}

function alLlegarEvento(datos) {
  let evento;
  try { evento = JSON.parse(datos); } catch (e) { return; }
  if (evento.tipo !== 'alerta' || !evento.alerta) return; // los "latidos" solo mantienen viva la conexión
  const alerta = evento.alerta;
  if (estado.alertas.some((a) => a.id === alerta.id)) return;
  estado.alertas.unshift(alerta);
  pintarAlertas();
  avisar('🔔 Alerta de rendimiento', alerta.mensaje, 9000);
  // Si el tutor está viendo a ese alumno, se refresca su progreso.
  if (estado.hijoActual && estado.hijoActual.id === alerta.alumnoId && estado.pestana === 'progreso') cargarProgreso();
}

// ------------------------------------------------------------------ dirección

async function cargarCapturas() {
  const lista = vaciar($('#lista-capturas'));
  lista.append(el('p', { class: 'vacio' }, 'Cargando…'));
  try {
    const capturas = await api('/direccion/capturas-pendientes');
    vaciar(lista);
    if (capturas.length === 0) {
      lista.append(el('p', { class: 'vacio' }, 'Todos los profesores están al corriente.'));
      return;
    }
    const cuerpo = el('tbody');
    for (const c of capturas) {
      cuerpo.append(el('tr', {},
        el('td', {}, c.profesores || '—'),
        el('td', {}, c.materia),
        el('td', {}, c.tarea),
        el('td', {}, fecha(c.fechaLimiteCaptura, true)),
        el('td', { class: 'num' }, String(c.entregasSinCalificar)),
        el('td', { class: 'num' }, c.diasDeRetraso + (c.diasDeRetraso === 1 ? ' día' : ' días'))));
    }
    lista.append(
      el('table', { class: 'tabla' },
        el('thead', {}, el('tr', {},
          el('th', {}, 'Profesor'), el('th', {}, 'Materia'), el('th', {}, 'Tarea'),
          el('th', {}, 'Plazo'), el('th', {}, 'Sin calificar'), el('th', {}, 'Retraso'))),
        cuerpo),
      el('p', { class: 'nota' }, 'Última revisión del Adaptador: ' + fecha(capturas[0].detectadaEn)));
  } catch (e) {
    vaciar(lista).append(el('p', { class: 'error' }, e.message));
  }
}

// ------------------------------------------------------------------ navegación y avisos

function mostrarPestana(nombre) {
  estado.pestana = nombre;
  for (const p of ['progreso', 'mensajes', 'alertas']) {
    $('#pestana-' + p).hidden = p !== nombre;
  }
  for (const boton of document.querySelectorAll('.pestanas button')) {
    boton.classList.toggle('activa', boton.dataset.pestana === nombre);
  }
  $('#hijos').hidden = nombre === 'alertas' || estado.hijos.length < 2;
  window.scrollTo(0, 0);
}

function avisar(titulo, texto, duracion = 5000) {
  const aviso = el('div', { class: 'aviso-emergente', role: 'alert' }, el('strong', {}, titulo), texto);
  $('#avisos').append(aviso);
  setTimeout(() => aviso.remove(), duracion);
}

// ------------------------------------------------------------------ arranque

document.addEventListener('DOMContentLoaded', () => {
  $('#form-login').addEventListener('submit', iniciarSesion);
  $('#form-mensaje').addEventListener('submit', enviarMensaje);
  $('#msg-materia').addEventListener('change', llenarProfesores);
  $('#btn-actualizar-capturas').addEventListener('click', cargarCapturas);
  for (const boton of document.querySelectorAll('[data-accion="salir"]')) {
    boton.addEventListener('click', () => cerrarSesion());
  }
  for (const boton of document.querySelectorAll('.pestanas button')) {
    boton.addEventListener('click', () => mostrarPestana(boton.dataset.pestana));
  }

  // Si ya había una sesión vigente en esta pestaña, se retoma.
  try {
    const guardada = JSON.parse(sessionStorage.getItem(CLAVE_SESION) || 'null');
    if (guardada && guardada.token && new Date(guardada.expiraEn) > new Date()) {
      estado.sesion = guardada;
      entrar().catch((e) => cerrarSesion(e.message));
      return;
    }
  } catch (e) {
    // sesión guardada ilegible: se ignora
  }
  mostrarVista('login');
});
