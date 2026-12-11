<?php
// Ajustes de Moodle para la prueba de concepto "Sistema Escuela".
// La imagen de Docker carga los archivos de /etc/moodle/config.d/ ANTES de iniciar Moodle.
// No es código de Moodle: es su archivo de configuración, igual que config.php.

// 1) Acceso desde la red interna de Docker.
//    Moodle solo atiende peticiones dirigidas a su URL pública ($CFG->wwwroot, la que usan
//    alumnos y profesores en el navegador) y redirige cualquier otra. El API Backend y el
//    Adaptador lo llaman por la red interna como http://moodle:8080, así que para ese nombre
//    (y solo para ese) se le indica a Moodle que la petición es válida.
$hostsinternos = ['moodle:8080'];
if (!empty($_SERVER['HTTP_HOST']) && in_array($_SERVER['HTTP_HOST'], $hostsinternos, true)) {
    $CFG->wwwroot = 'http://' . $_SERVER['HTTP_HOST'];
}
unset($hostsinternos);

// 2) El ambiente de demostración no tiene servidor de correo: Moodle no intenta enviar correos.
//    Los mensajes siguen llegando a la bandeja de mensajes dentro de Moodle.
$CFG->noemailever = true;
