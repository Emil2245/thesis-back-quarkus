package ec.uce.propuestas.documentos.render;

import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1;
import ec.uce.propuestas.documentos.contract.CronogramaProjectionV1.MspdiRow;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashSet;
import java.util.UUID;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Element;

/** Renders the captured MSPDI values using the Project 2007 profile. */
public final class CronogramaMspdiRenderer {
    private static final String NS = "http://schemas.microsoft.com/project/2007";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss'Z'");

    private CronogramaMspdiRenderer() {}

    public static byte[] renderizar(CronogramaProjectionV1 projection) {
        if (projection == null || projection.mspdi() == null || !"mspdi".equals(projection.format())) {
            throw new IllegalArgumentException("Se requiere una proyección MSPDI");
        }
        var p = projection.mspdi();
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setExpandEntityReferences(false);
            var doc = factory.newDocumentBuilder().newDocument();
            var root = doc.createElementNS(NS, "Project");
            root.setAttributeNS(
                    XMLConstants.XMLNS_ATTRIBUTE_NS_URI, "xmlns:xsi", XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI);
            root.setAttributeNS(
                    XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI,
                    "xsi:schemaLocation",
                    NS + " " + NS + "/mspdi_pj12.xsd");
            doc.appendChild(root);
            LocalDate start = LocalDate.parse(p.startDate());
            String now = DATE.format(OffsetDateTime.now(ZoneOffset.UTC));
            put(root, "SaveVersion", "12");
            put(root, "UID", Integer.toString(uid(p.projectUid(), 1)));
            put(root, "Name", p.projectName());
            put(root, "Title", p.projectName());
            put(root, "Subject", "Cronograma valorado de trabajos");
            put(root, "Company", "Sistema APU");
            put(root, "Manager", "Sistema APU");
            put(root, "Author", "Sistema APU");
            put(root, "CreationDate", now);
            put(root, "Revision", "1");
            put(root, "LastSaved", now);
            put(root, "ScheduleFromStart", "true");
            put(root, "StartDate", date(start));
            put(root, "FinishDate", date(inicioPeriodo(start, p.timeUnit(), p.periodCount() + 1)));
            put(root, "CurrencyCode", "USD");
            put(root, "CurrencySymbolPosition", "1");
            put(root, "CalendarUID", "1");
            put(root, "DefaultStartTime", "08:00:00");
            put(root, "DefaultFinishTime", "17:00:00");
            put(root, "MinutesPerDay", "480");
            put(root, "MinutesPerWeek", "2400");
            put(root, "DaysPerMonth", "20");
            put(root, "DefaultTaskType", "1");
            put(root, "DefaultFixedCostAccrual", "3");
            put(root, "DefaultStandardRate", "0");
            put(root, "DefaultOvertimeRate", "0");
            put(root, "DurationFormat", "7");
            put(root, "WorkFormat", "3");
            put(root, "HonorConstraints", "true");
            put(root, "EarnedValueMethod", "0");
            put(root, "InsertedProjectsLikeSummary", "true");
            put(root, "MultipleCriticalPaths", "false");
            put(root, "NewTasksEffortDriven", "true");
            put(root, "NewTasksEstimated", "true");
            put(root, "SplitsInProgressTasks", "true");
            put(root, "SpreadActualCost", "true");
            put(root, "SpreadPercentComplete", "false");
            put(root, "WeekStartDay", "1");
            put(root, "AutoAddNewResourcesAndTasks", "true");
            put(root, "CurrentDate", now);
            var calendar = child(child(root, "Calendars"), "Calendar");
            put(calendar, "UID", "1");
            put(calendar, "Name", "Standard");
            put(calendar, "IsBaseCalendar", "true");
            put(calendar, "BaseCalendarUID", "-1");
            var days = child(calendar, "WeekDays");
            for (int day : new int[] {2, 3, 4, 5, 6, 1, 7}) {
                var weekday = child(days, "WeekDay");
                put(weekday, "DayType", Integer.toString(day));
                boolean working = day >= 2 && day <= 6;
                put(weekday, "DayWorking", Boolean.toString(working));
                if (working) {
                    var times = child(weekday, "WorkingTimes");
                    var morning = child(times, "WorkingTime");
                    put(morning, "FromTime", "08:00:00");
                    put(morning, "ToTime", "12:00:00");
                    var afternoon = child(times, "WorkingTime");
                    put(afternoon, "FromTime", "13:00:00");
                    put(afternoon, "ToTime", "17:00:00");
                }
            }
            var tasks = child(root, "Tasks");
            var used = new HashSet<Integer>();
            int id = 1;
            for (MspdiRow row : p.rows()) {
                var task = child(tasks, "Task");
                int taskUid = uid(row.rubroUid(), 1000);
                while (!used.add(taskUid)) taskUid = taskUid == Integer.MAX_VALUE ? 1000 : taskUid + 1;
                put(task, "UID", Integer.toString(taskUid));
                String posicion = Integer.toString(id++);
                put(task, "ID", posicion);
                put(task, "Name", row.description());
                put(task, "Type", "1");
                put(task, "IsNull", "false");
                put(task, "CreateDate", now);
                put(task, "WBS", row.item());
                // Todas las tareas están en el nivel 1: su número de esquema es la posición. El ítem va en WBS.
                put(task, "OutlineNumber", posicion);
                put(task, "OutlineLevel", "1");
                put(task, "Priority", "500");
                // Fechas y duración del primer al último período activo; los huecos quedan en Notes.
                int primero = row.activePeriods().isEmpty() ? 1 : Collections.min(row.activePeriods());
                int ultimo = row.activePeriods().isEmpty() ? 1 : Collections.max(row.activePeriods());
                LocalDate inicio = inicioPeriodo(start, p.timeUnit(), primero);
                LocalDate fin = inicioPeriodo(start, p.timeUnit(), ultimo + 1);
                put(task, "Start", date(inicio));
                put(task, "Finish", date(fin));
                put(task, "Duration", "PT" + horasLaborables(inicio, fin) + "H0M0S");
                put(task, "DurationFormat", "7");
                put(task, "Work", "PT0H0M0S");
                put(task, "FixedCost", importe(row.totalPrice()));
                put(task, "FixedCostAccrual", "3");
                // Es una planificación: nada está ejecutado todavía.
                put(task, "PercentComplete", "0");
                put(task, "PercentWorkComplete", "0");
                put(task, "Cost", importe(row.totalPrice()));
                put(task, "OvertimeCost", "0");
                put(task, "OvertimeWork", "PT0H0M0S");
                put(task, "ActualDuration", "PT0H0M0S");
                put(task, "ActualCost", "0");
                put(task, "ActualOvertimeCost", "0");
                put(task, "ActualWork", "PT0H0M0S");
                put(task, "ActualOvertimeWork", "PT0H0M0S");
                put(task, "RegularWork", "PT0H0M0S");
                put(task, "ACWP", "0");
                put(task, "CV", "0");
                // «Debe comenzar el»: no hay dependencias, y sin esto el programa mueve la tarea al inicio al
                // recalcular.
                put(task, "ConstraintType", "2");
                put(task, "CalendarUID", "1");
                put(task, "ConstraintDate", date(inicio));
                put(task, "IgnoreResourceCalendar", "false");
                String periods = periods(row);
                put(
                        task,
                        "Notes",
                        "Codigo: " + safe(row.code()) + "\nUnidad: " + safe(row.unit())
                                + "\nCantidad: " + decimal(row.quantity(), "") + "\nPeso (%): "
                                + puntos(row.weight(), "")
                                + "\nPeriodo unidad: " + safe(p.timeUnit()) + "\nNumero periodos: " + p.periodCount()
                                + "\nPeriodos activos: " + periods);
                put(task, "EarnedValueMethod", "0");
                // Identificadores de PjCustomField: Text1 a Text4, Number1, Number2 y Cost1.
                attribute(task, "188743731", row.code());
                attribute(task, "188743734", row.unit());
                attribute(task, "188743737", row.item());
                attribute(task, "188743740", periods);
                attribute(task, "188743767", puntos(row.weight(), ""));
                attribute(task, "188743768", decimal(row.quantity(), ""));
                attribute(task, "188743786", importe(row.unitPrice()));
            }
            child(root, "Resources");
            var transformers = TransformerFactory.newInstance();
            transformers.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            transformers.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            transformers.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
            var transformer = transformers.newTransformer();
            transformer.setOutputProperty(OutputKeys.INDENT, "no");
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
            transformer.setOutputProperty(OutputKeys.STANDALONE, "no");
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            var output = new ByteArrayOutputStream();
            transformer.transform(new DOMSource(doc), new StreamResult(output));
            return output.toByteArray();
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (Exception e) {
            throw new RuntimeException("No se pudo generar el MSPDI XML del cronograma", e);
        }
    }

    private static Element child(Element parent, String name) {
        var e = parent.getOwnerDocument().createElementNS(NS, name);
        parent.appendChild(e);
        return e;
    }

    private static void put(Element parent, String name, String value) {
        child(parent, name).setTextContent(safe(value));
    }

    private static void attribute(Element task, String field, String value) {
        var ea = child(task, "ExtendedAttribute");
        put(ea, "FieldID", field);
        put(ea, "Value", value);
    }

    private static String periods(MspdiRow row) {
        var result = new StringBuilder();
        for (int i = 0; i < row.activePeriods().size(); i++) {
            if (i > 0) result.append(';');
            result.append(row.activePeriods().get(i))
                    .append(':')
                    .append(puntos(row.percentages().get(i), "0.0000"));
        }
        return result.toString();
    }

    /** 4 decimales: los campos de texto de Project admiten 255 caracteres y llevan todos los períodos. */
    private static String puntos(String value, String fallback) {
        return value == null
                ? fallback
                : new BigDecimal(value).setScale(4, RoundingMode.HALF_UP).toPlainString();
    }

    private static String decimal(String value, String fallback) {
        return value == null ? fallback : new BigDecimal(value).toPlainString();
    }

    /** Project guarda los importes en centésimas de la moneda: 246.80 se escribe 24680. */
    private static String importe(String value) {
        return value == null
                ? "0"
                : new BigDecimal(value).movePointRight(2).stripTrailingZeros().toPlainString();
    }

    private static String safe(String value) {
        if (value == null) return "";
        if (value.codePoints()
                .anyMatch(code -> !(code == 0x9
                        || code == 0xA
                        || code == 0xD
                        || (code >= 0x20 && code <= 0xD7FF)
                        || (code >= 0xE000 && code <= 0xFFFD)
                        || (code >= 0x10000 && code <= 0x10FFFF)))) {
            throw new IllegalArgumentException("Invalid XML 1.0 character in cronograma projection");
        }
        return value;
    }

    /** Primer día del período {@code n} (1-based): semanas de 7 días o meses calendario. */
    static LocalDate inicioPeriodo(LocalDate start, String timeUnit, int n) {
        return "MES".equals(timeUnit) ? start.plusMonths(n - 1L) : start.plusWeeks(n - 1L);
    }

    /** Horas del calendario Standard (lunes a viernes, 8 h) entre {@code desde} y {@code hasta}, sin incluirlo. */
    static long horasLaborables(LocalDate desde, LocalDate hasta) {
        return desde.datesUntil(hasta)
                        .filter(d -> d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY)
                        .count()
                * 8;
    }

    private static String date(LocalDate date) {
        return DATE.format(date.atStartOfDay().atOffset(ZoneOffset.UTC));
    }

    private static int uid(String value, int offset) {
        if (value == null) return offset;
        UUID uuid = UUID.fromString(value);
        long mixed = Math.abs(uuid.getLeastSignificantBits() ^ uuid.getMostSignificantBits());
        int candidate = (int) (mixed % 2_000_000_000L);
        return (candidate <= 0 ? 1 : candidate) + offset;
    }
}
