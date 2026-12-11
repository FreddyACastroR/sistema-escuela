<?php
// Aprovisionamiento automático de Moodle para la prueba de concepto "Sistema Escuela".
//
// Qué hace (es IDEMPOTENTE: se puede ejecutar varias veces sin duplicar nada):
//   1. Activa los Web Services de Moodle y el protocolo REST.
//   2. Crea el rol "Integración Escolar" con los permisos MÍNIMOS que necesitan
//      el API Backend y el Adaptador (no es administrador y no puede calificar).
//   3. Crea el usuario de servicio "ws_integracion", el servicio externo con la
//      lista cerrada de funciones permitidas y su token (tomado de MOODLE_WS_TOKEN).
//   4. Carga datos de prueba: materias, profesores, alumnos, tareas, entregas y
//      calificaciones, con los escenarios que se muestran en el demo.
//
// Cómo se ejecuta:
//   - En Docker corre solo, una vez, después de instalar Moodle (la imagen ejecuta
//     lo que haya en /docker-entrypoint-init.d).
//   - A mano:  docker compose exec -u www-data moodle php /docker-entrypoint-init.d/10-aprovisionar.php
//
// NO modifica el código de Moodle: solo usa su API interna para configurar y cargar datos,
// igual que lo haría un administrador desde la interfaz web.

define('CLI_SCRIPT', true);

// --- Localizar config.php de Moodle (la imagen ejecuta este script desde la carpeta del código) ---
$candidatos = array_filter([
    getenv('MOODLE_CODE_DIR') ?: null,
    getcwd(),
    '/var/www/moodle',
    '/var/www/html',
]);
$config = null;
foreach ($candidatos as $dir) {
    if (is_readable($dir . '/config.php')) {
        $config = $dir . '/config.php';
        break;
    }
}
if ($config === null) {
    fwrite(STDERR, "No se encontró config.php de Moodle. Define MOODLE_CODE_DIR.\n");
    exit(1);
}
require($config);

// Durante la carga de datos Moodle no debe intentar enviar correos de notificación.
$CFG->noemailever = true;

require_once($CFG->libdir . '/clilib.php');
require_once($CFG->libdir . '/adminlib.php');
require_once($CFG->libdir . '/accesslib.php');
require_once($CFG->libdir . '/gradelib.php');
require_once($CFG->libdir . '/testing/generator/lib.php');
require_once($CFG->dirroot . '/webservice/lib.php');
require_once($CFG->dirroot . '/mod/assign/locallib.php');
require_once($CFG->dirroot . '/user/lib.php');

/** Imprime una línea de avance. */
function paso(string $texto): void {
    mtrace('[escuela] ' . $texto);
}

/** Lee una variable de entorno o regresa el valor por defecto. */
function entorno(string $nombre, string $defecto = ''): string {
    $valor = getenv($nombre);
    return ($valor === false || $valor === '') ? $defecto : $valor;
}

// El script actúa como el administrador del sitio.
$admin = get_admin();
\core\session\manager::set_user($admin);

$sistema = context_system::instance();
$generador = new testing_data_generator();

// =====================================================================================
// 1. Web Services + protocolo REST
// =====================================================================================
set_config('enablewebservices', 1);
$protocolos = array_filter(explode(',', (string) get_config('core', 'webserviceprotocols')));
if (!in_array('rest', $protocolos, true)) {
    $protocolos[] = 'rest';
    set_config('webserviceprotocols', implode(',', $protocolos));
}
paso('Web Services activados (protocolo REST).');

// =====================================================================================
// 2. Rol de integración con permisos mínimos
// =====================================================================================
const ROL_INTEGRACION = 'integracion_escolar';

// Lista verificada contra un Moodle 4.5 real: con estos permisos funcionan todas las llamadas
// del Backend y del Adaptador, y al quitar cualquiera de ellos alguna deja de funcionar.
$permisos = [
    'webservice/rest:use',              // usar el protocolo REST
    'moodle/course:view',               // ver las materias sin estar inscrito en ellas
    'moodle/course:viewparticipants',   // listar alumnos y profesores de una materia
    'moodle/user:viewdetails',          // nombre de alumnos y profesores
    'moodle/user:viewalldetails',       // matrícula (idnumber) de los alumnos
    'mod/assign:view',                  // ver las tareas
    'mod/assign:viewgrades',            // ver las entregas y si ya fueron calificadas (solo lectura)
    'moodle/grade:viewall',             // calificaciones de la boleta
    'gradereport/user:view',            // reporte de calificaciones por alumno
    'moodle/site:messageanyuser',       // enviar a un profesor el mensaje de un tutor
];

$rolid = $DB->get_field('role', 'id', ['shortname' => ROL_INTEGRACION]);
if (!$rolid) {
    $rolid = create_role(
        'Integración Escolar',
        ROL_INTEGRACION,
        'Cuenta de servicio del API Backend Escolar y del Adaptador de Calificaciones. Permisos mínimos.'
    );
    set_role_contextlevels($rolid, [CONTEXT_SYSTEM]);
    paso('Rol "Integración Escolar" creado.');
}
foreach ($permisos as $permiso) {
    assign_capability($permiso, CAP_ALLOW, $rolid, $sistema->id, true);
}
// Si el rol tenía algún permiso que ya no está en la lista, se le retira.
foreach ($DB->get_records('role_capabilities', ['roleid' => $rolid, 'contextid' => $sistema->id]) as $actual) {
    if (!in_array($actual->capability, $permisos, true)) {
        unassign_capability($actual->capability, $rolid, $sistema->id);
    }
}
$sistema->mark_dirty();

// =====================================================================================
// 3. Usuario de servicio, servicio externo y token
// =====================================================================================
$usuarioservicio = $DB->get_record('user', ['username' => 'ws_integracion', 'deleted' => 0]);
if (!$usuarioservicio) {
    $usuarioservicio = $generador->create_user([
        'username' => 'ws_integracion',
        'firstname' => 'Mensajería',
        'lastname' => 'Tutores (App Escolar)',
        'email' => 'integracion@escuela.test',
        'password' => bin2hex(random_bytes(24)) . 'A#a1', // nadie inicia sesión con esta cuenta
        'auth' => 'manual',
    ]);
    paso('Usuario de servicio ws_integracion creado.');
}
role_assign($rolid, $usuarioservicio->id, $sistema->id);

// Preferencia: esta cuenta no recibe correos de notificación.
set_user_preference('message_provider_moodle_instantmessage_enabled', 'popup', $usuarioservicio->id);

$funciones = [
    'core_webservice_get_site_info',
    'core_user_get_users_by_field',
    'core_course_get_courses',
    'core_enrol_get_users_courses',
    'core_enrol_get_enrolled_users',
    'mod_assign_get_assignments',
    'mod_assign_get_submissions',
    'gradereport_user_get_grade_items',
    'core_message_send_instant_messages',
    'core_comment_add_comments',
];

$wsmanager = new webservice();
$servicio = $DB->get_record('external_services', ['shortname' => 'integracion_escolar']);
if (!$servicio) {
    $servicio = (object) [
        'name' => 'Integración Escolar',
        'shortname' => 'integracion_escolar',
        'enabled' => 1,
        'restrictedusers' => 1,   // solo los usuarios autorizados explícitamente
        'downloadfiles' => 0,
        'uploadfiles' => 0,
    ];
    $servicio->id = $wsmanager->add_external_service($servicio);
    paso('Servicio externo "Integración Escolar" creado.');
}
foreach ($funciones as $funcion) {
    if (!$wsmanager->service_function_exists($funcion, $servicio->id)) {
        $wsmanager->add_external_function_to_service($funcion, $servicio->id);
    }
}
foreach ($DB->get_records('external_services_functions', ['externalserviceid' => $servicio->id]) as $actual) {
    if (!in_array($actual->functionname, $funciones, true)) {
        $wsmanager->remove_external_function_from_service($actual->functionname, $servicio->id);
    }
}
if (!$DB->record_exists('external_services_users', ['externalserviceid' => $servicio->id, 'userid' => $usuarioservicio->id])) {
    $wsmanager->add_ws_authorised_user((object) [
        'externalserviceid' => $servicio->id,
        'userid' => $usuarioservicio->id,
    ]);
}

$token = entorno('MOODLE_WS_TOKEN');
if (!preg_match('/^[A-Za-z0-9]{32,64}$/', $token)) {
    fwrite(STDERR, "[escuela] ERROR: define MOODLE_WS_TOKEN (32 a 64 letras o dígitos) en el archivo .env\n");
    exit(1);
}
$registro = $DB->get_record('external_tokens', ['externalserviceid' => $servicio->id, 'userid' => $usuarioservicio->id]);
if (!$registro) {
    $generado = \core_external\util::generate_token(
        EXTERNAL_TOKEN_PERMANENT,
        $servicio,
        (int) $usuarioservicio->id,
        $sistema,
        0,
        '',
        'API Backend y Adaptador'
    );
    $registro = $DB->get_record('external_tokens', ['token' => $generado], '*', MUST_EXIST);
}
if ($registro->token !== $token) {
    // El token se fija desde la configuración para que los servicios lo conozcan sin copiarlo a mano.
    $DB->set_field('external_tokens', 'token', $token, ['id' => $registro->id]);
}
paso('Token del servicio configurado desde MOODLE_WS_TOKEN.');

// =====================================================================================
// 4. Datos de prueba
// =====================================================================================
$clave = entorno('MOODLE_DEMO_PASSWORD', 'Escuela#2026');
$ahora = time();
$dia = DAYSECS;

/** Crea (o regresa) un usuario por su nombre de usuario. */
function usuario(testing_data_generator $gen, string $username, string $nombre, string $apellidos,
        string $matricula, string $clave): stdClass {
    global $DB;
    $existente = $DB->get_record('user', ['username' => $username, 'deleted' => 0]);
    if ($existente) {
        return $existente;
    }
    return $gen->create_user([
        'username' => $username,
        'firstname' => $nombre,
        'lastname' => $apellidos,
        'idnumber' => $matricula,
        'email' => $username . '@escuela.test',
        'password' => $clave,
        'auth' => 'manual',
        'lang' => 'es',
        'country' => 'MX',
        'city' => 'Guasave',
    ]);
}

// --- Categoría y materias (idnumber = clave de la materia en Control Escolar) ---
$categoria = $DB->get_record('course_categories', ['idnumber' => 'SEC-1A']);
if (!$categoria) {
    $categoria = $generador->create_category(['name' => 'Secundaria 1° A', 'idnumber' => 'SEC-1A']);
}

$materias = [
    'MAT1A' => 'Matemáticas 1° A',
    'ESP1A' => 'Español 1° A',
    'CIE1A' => 'Ciencias 1° A',
];
$cursos = [];
foreach ($materias as $clavemateria => $nombre) {
    $curso = $DB->get_record('course', ['idnumber' => $clavemateria]);
    if (!$curso) {
        $curso = $generador->create_course([
            'fullname' => $nombre,
            'shortname' => $clavemateria,
            'idnumber' => $clavemateria,
            'category' => $categoria->id,
            'startdate' => $ahora - 60 * $dia,
            'lang' => 'es',
        ]);
        paso("Materia creada: $nombre ($clavemateria).");
    }
    $cursos[$clavemateria] = $curso;
}

// --- Profesores (uno por materia) ---
$profesores = [
    'MAT1A' => usuario($generador, 'prof.garcia', 'Laura', 'García Ruiz', 'P-1001', $clave),
    'ESP1A' => usuario($generador, 'prof.mendoza', 'Carlos', 'Mendoza Vega', 'P-1002', $clave),
    'CIE1A' => usuario($generador, 'prof.rios', 'Elena', 'Ríos Castillo', 'P-1003', $clave),
];

// --- Alumnos (idnumber = matrícula) ---
$alumnos = [
    'ana' => usuario($generador, 'ana.lopez', 'Ana', 'López Torres', 'A2026001', $clave),
    'luis' => usuario($generador, 'luis.lopez', 'Luis', 'López Torres', 'A2026002', $clave),
    'sofia' => usuario($generador, 'sofia.ramirez', 'Sofía', 'Ramírez Díaz', 'A2026003', $clave),
    'diego' => usuario($generador, 'diego.herrera', 'Diego', 'Herrera Cruz', 'A2026004', $clave),
];

// --- Inscripciones ---
foreach ($cursos as $clavemateria => $curso) {
    $contexto = context_course::instance($curso->id);
    if (!is_enrolled($contexto, $profesores[$clavemateria]->id)) {
        $generador->enrol_user($profesores[$clavemateria]->id, $curso->id, 'editingteacher');
    }
    foreach ($alumnos as $alumno) {
        if (!is_enrolled($contexto, $alumno->id)) {
            $generador->enrol_user($alumno->id, $curso->id, 'student');
        }
    }
}
paso('Profesores y alumnos inscritos en sus materias.');

// --- Tareas ---
// La etiqueta #aval-tutor en la descripción es la convención para indicar que la tarea
// debe quedar avalada por el tutor. El profesor la escribe desde Moodle; Moodle no se modifica.
const ETIQUETA_AVAL = '#aval-tutor';

// Días que tiene el profesor para capturar la calificación después de la fecha de entrega.
const DIAS_PARA_CALIFICAR = 5;

// materia => lista de [nombre, descripción, días respecto a hoy para la fecha límite, ¿requiere aval?,
//                      entregas (alumno => días antes de la fecha límite), calificaciones (alumno => puntos)]
$tareas = [
    'MAT1A' => [
        ['Tarea 1: Fracciones', 'Resuelve los ejercicios de la página 24.', -20, false,
            ['ana' => 2, 'luis' => 1, 'sofia' => 3, 'diego' => 0],
            ['ana' => 95, 'luis' => 70, 'sofia' => 88, 'diego' => 60]],
        ['Proyecto: Geometría en casa', 'Mide tres objetos de tu casa y calcula su área.', -10, true,
            ['ana' => 2, 'luis' => 1, 'sofia' => 2],
            ['ana' => 92, 'luis' => 55, 'sofia' => 85]],
        ['Tarea 3: Ecuaciones de primer grado', 'Resuelve las diez ecuaciones del cuadernillo.', 5, false,
            ['ana' => 6, 'sofia' => 6],
            []],
    ],
    'ESP1A' => [
        ['Ensayo: Mi libro favorito', 'Escribe un ensayo de una cuartilla.', -15, true,
            ['ana' => 3, 'luis' => 1, 'sofia' => 2, 'diego' => 1],
            ['ana' => 90, 'luis' => 82, 'sofia' => 94, 'diego' => 75]],
        // Entregada por todos y SIN calificar después de la fecha límite:
        // es el caso de "profesor que no capturó a tiempo".
        ['Reporte de lectura', 'Reporte del capítulo 3 del libro de lecturas.', -8, false,
            ['ana' => 1, 'luis' => 1, 'sofia' => 2, 'diego' => 1],
            []],
    ],
    'CIE1A' => [
        ['Práctica: El ciclo del agua', 'Dibuja y explica las etapas del ciclo del agua.', -12, false,
            ['ana' => 2, 'luis' => 2, 'sofia' => 1, 'diego' => 1],
            ['ana' => 88, 'luis' => 78, 'sofia' => 91, 'diego' => 58]],
        ['Maqueta del sistema solar', 'Construye una maqueta con materiales reciclados.', 7, true,
            ['ana' => 8],
            []],
    ],
];

$generadortareas = $generador->get_plugin_generator('mod_assign');

foreach ($tareas as $clavemateria => $lista) {
    $curso = $cursos[$clavemateria];
    $profesor = $profesores[$clavemateria];

    foreach ($lista as [$nombre, $descripcion, $diaslimite, $requiereaval, $entregas, $calificaciones]) {
        $limite = $ahora + $diaslimite * $dia;

        $tarea = $DB->get_record('assign', ['course' => $curso->id, 'name' => $nombre]);
        if ($tarea) {
            continue; // ya existe: no se duplican ni la tarea ni sus entregas
        }

        $intro = '<p>' . $descripcion . '</p>';
        if ($requiereaval) {
            $intro .= '<p>Esta tarea requiere el aval del tutor. ' . ETIQUETA_AVAL . '</p>';
        }
        $modulo = $generador->create_module('assign', [
            'course' => $curso->id,
            'name' => $nombre,
            'intro' => $intro,
            'introformat' => FORMAT_HTML,
            'duedate' => $limite,
            // Fecha límite para que el profesor capture la calificación (campo nativo de Moodle:
            // "Recordarme calificar antes de"). El Adaptador la usa para detectar capturas tardías.
            'gradingduedate' => $limite + DIAS_PARA_CALIFICAR * $dia,
            'allowsubmissionsfromdate' => $ahora - 45 * $dia,
            'grade' => 100,
            'assignsubmission_onlinetext_enabled' => 1,
            'assignsubmission_file_enabled' => 0,
            'assignfeedback_comments_enabled' => 1,
            'submissiondrafts' => 0,
        ]);

        // Entregas de los alumnos.
        foreach ($entregas as $quien => $diasantes) {
            $alumno = $alumnos[$quien];
            $generadortareas->create_submission([
                'userid' => $alumno->id,
                'cmid' => $modulo->cmid,
                'onlinetext' => '<p>Entrega de ' . fullname($alumno) . ' para "' . $nombre . '".</p>',
            ]);
            // La fecha de entrega se ajusta para que el historial sea realista.
            $cuando = $limite - $diasantes * $dia;
            $DB->set_field('assign_submission', 'timecreated', $cuando,
                ['assignment' => $modulo->id, 'userid' => $alumno->id]);
            $DB->set_field('assign_submission', 'timemodified', $cuando,
                ['assignment' => $modulo->id, 'userid' => $alumno->id]);
        }

        // Calificaciones capturadas por el profesor de la materia.
        if ($calificaciones) {
            \core\session\manager::set_user($profesor);
            [$c, $cm] = get_course_and_cm_from_cmid($modulo->cmid, 'assign');
            $assign = new assign(context_module::instance($cm->id), $cm, $c);
            foreach ($calificaciones as $quien => $puntos) {
                $nota = $assign->get_user_grade($alumnos[$quien]->id, true);
                $nota->grade = $puntos;
                $nota->grader = $profesor->id;
                $assign->update_grade($nota);
            }
            \core\session\manager::set_user($admin);
        }
        paso("Tarea creada en $clavemateria: $nombre" . ($requiereaval ? ' (requiere aval)' : ''));
    }
}

// Recalcula la boleta de cada materia para que los promedios queden listos.
foreach ($cursos as $curso) {
    grade_regrade_final_grades($curso->id);
}

purge_all_caches();

paso('Listo. Datos de prueba cargados.');
paso('  Profesores: prof.garcia, prof.mendoza, prof.rios');
paso('  Alumnos:    ana.lopez, luis.lopez, sofia.ramirez, diego.herrera');
paso('  La contraseña de todos es la de MOODLE_DEMO_PASSWORD.');
