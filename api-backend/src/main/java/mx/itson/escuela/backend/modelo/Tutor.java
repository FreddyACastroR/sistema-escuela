package mx.itson.escuela.backend.modelo;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * Cuenta de la app. Los tutores NO son usuarios de Moodle: se registran aquí, en la BD del Backend.
 * El rol "direccion" es para el personal que consulta qué profesores no capturaron a tiempo.
 */
@Entity
@Table(name = "tutor")
public class Tutor extends PanacheEntity {

    public static final String ROL_TUTOR = "tutor";
    public static final String ROL_DIRECCION = "direccion";

    @Column(nullable = false)
    public String nombre;

    @Column(nullable = false, unique = true)
    public String correo;

    /** Contraseña cifrada con BCrypt (nunca se guarda en claro). */
    @Column(nullable = false)
    public String claveHash;

    @Column(nullable = false)
    public String rol;

    public static Tutor porCorreo(String correo) {
        return find("correo", correo).firstResult();
    }
}
