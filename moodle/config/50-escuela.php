<?php
// Ajustes de Moodle para la prueba de concepto "Sistema Escuela".
// La imagen de Docker carga los archivos de /etc/moodle/config.d/ ANTES de iniciar Moodle.
// No es código de Moodle: es su archivo de configuración, igual que config.php.

// 1) Solo HTTPS.
//    El servidor web de la imagen conserva un puerto HTTP interno que usa su propia revisión de
//    salud (desde 127.0.0.1). Cualquier otra petición que no llegue cifrada se rechaza aquí,
//    antes de que Moodle la procese: ni el portal ni los Web Services responden en claro.
if (PHP_SAPI !== 'cli') {
    $escifrada = !empty($_SERVER['HTTPS']) && strtolower((string) $_SERVER['HTTPS']) !== 'off';
    $eslocal = in_array($_SERVER['REMOTE_ADDR'] ?? '', ['127.0.0.1', '::1'], true);
    if (!$escifrada && !$eslocal) {
        http_response_code(403);
        header('Content-Type: text/plain; charset=utf-8');
        exit("Este servidor Moodle solo atiende por HTTPS.\n");
    }
    unset($escifrada, $eslocal);
}

// 2) Acceso desde la red interna de Docker.
//    Moodle solo atiende peticiones dirigidas a su URL pública ($CFG->wwwroot, la que usan
//    alumnos y profesores en el navegador) y redirige cualquier otra. El API Backend y el
//    Adaptador lo llaman por la red interna como https://moodle:8080, así que para ese nombre
//    (y solo para ese) se le indica a Moodle que la petición es válida.
$hostsinternos = ['moodle:8080'];
if (!empty($_SERVER['HTTP_HOST']) && in_array($_SERVER['HTTP_HOST'], $hostsinternos, true)) {
    $CFG->wwwroot = 'https://' . $_SERVER['HTTP_HOST'];
}
unset($hostsinternos);

// 3) El ambiente de demostración no tiene servidor de correo: Moodle no intenta enviar correos.
//    Los mensajes siguen llegando a la bandeja de mensajes dentro de Moodle.
$CFG->noemailever = true;
