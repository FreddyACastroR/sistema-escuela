package mx.itson.escuela.controlescolar;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import io.quarkus.panache.common.Sort;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Calificación de un alumno en una materia y un periodo, tal como la guarda Control Escolar. */
@Entity
@Table(name = "calificacion")
public class Calificacion extends PanacheEntity {

    /** "matrícula|clave de materia|periodo". Es única: solo hay una calificación por alumno, materia y periodo. */
    @Column(nullable = false, unique = true)
    public String llave;

    @Column(nullable = false)
    public String matricula;

    public String alumno;

    @Column(nullable = false)
    public String claveMateria;

    public String materia;

    @Column(nullable = false)
    public String periodo;

    /** Escala 0.0 a 10.0 */
    @Column(nullable = false, precision = 4, scale = 1)
    public BigDecimal calificacion;

    public Instant registradaEn;

    public Instant actualizadaEn;

    /** Cuántas veces se ha recibido esta calificación (sirve para ver los envíos periódicos). */
    public int vecesRecibida;

    public static String llave(String matricula, String claveMateria, String periodo) {
        return matricula + "|" + claveMateria + "|" + periodo;
    }

    public static Calificacion buscar(String matricula, String claveMateria, String periodo) {
        return find("llave", llave(matricula, claveMateria, periodo)).firstResult();
    }

    public static List<Calificacion> todas() {
        return listAll(Sort.by("matricula").and("claveMateria").and("periodo"));
    }
}
