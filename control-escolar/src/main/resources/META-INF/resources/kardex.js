// Pantalla de consulta del sistema de Control Escolar (simulado).
'use strict';

const formato = new Intl.DateTimeFormat('es-MX', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', second: '2-digit' });

function celda(texto, clase) {
  const td = document.createElement('td');
  td.textContent = texto;
  if (clase) td.className = clase;
  return td;
}

async function cargar() {
  const estado = document.getElementById('estado');
  const contenedor = document.getElementById('tabla');
  try {
    const respuesta = await fetch('/api/calificaciones', { cache: 'no-store' });
    if (!respuesta.ok) throw new Error('HTTP ' + respuesta.status);
    const filas = await respuesta.json();

    contenedor.replaceChildren();
    if (filas.length === 0) {
      const vacio = document.createElement('div');
      vacio.className = 'vacio';
      vacio.textContent = 'Todavía no se ha recibido ninguna calificación.';
      contenedor.append(vacio);
    } else {
      const tabla = document.createElement('table');
      const cabecera = tabla.createTHead().insertRow();
      for (const titulo of ['Matrícula', 'Alumno', 'Materia', 'Periodo', 'Calificación', 'Última actualización', 'Veces recibida']) {
        const th = document.createElement('th');
        th.textContent = titulo;
        cabecera.append(th);
      }
      const cuerpo = tabla.createTBody();
      for (const f of filas) {
        const tr = cuerpo.insertRow();
        tr.append(
          celda(f.matricula),
          celda(f.alumno || ''),
          celda(f.claveMateria + (f.materia ? ' · ' + f.materia : '')),
          celda(f.periodo),
          celda(Number(f.calificacion).toFixed(1), 'num' + (Number(f.calificacion) < 7 ? ' baja' : '')),
          celda(f.actualizadaEn ? formato.format(new Date(f.actualizadaEn)) : ''),
          celda(String(f.vecesRecibida), 'num'));
      }
      contenedor.append(tabla);
    }
    estado.textContent = filas.length + ' calificación(es) registradas · consultado ' + formato.format(new Date());
  } catch (e) {
    estado.textContent = 'No se pudo consultar: ' + e.message;
  }
}

cargar();
setInterval(cargar, 5000);
