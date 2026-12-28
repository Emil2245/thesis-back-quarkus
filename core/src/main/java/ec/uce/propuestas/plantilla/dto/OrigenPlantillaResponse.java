package ec.uce.propuestas.plantilla.dto;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import ec.uce.propuestas.plantilla.entity.PlantillaApu;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * De qué documento publicado sale una plantilla de la biblioteca (plan 062); las demás no lo tienen.
 *
 * @param proyecto nombre corto de la obra, para mostrarlo en la lista
 * @param proceso  código del proceso de contratación
 * @param apu      código del APU en ese documento
 */
public record OrigenPlantillaResponse(String proyecto, String proceso, String apu) {

    private static final JsonFactory JSON = new JsonFactory();

    /**
     * Lee solo {@code origen}, sin cargar las líneas: la lista lo pide para cada plantilla. {@code null} si no lo
     * trae.
     */
    static OrigenPlantillaResponse de(String snapshot) {
        if (snapshot == null || !snapshot.contains("\"origen\"")) return null;
        try (JsonParser p = JSON.createParser(snapshot)) {
            if (p.nextToken() != JsonToken.START_OBJECT) return null;
            while (p.nextToken() == JsonToken.FIELD_NAME) {
                boolean esOrigen = "origen".equals(p.currentName());
                if (p.nextToken() == JsonToken.START_OBJECT && esOrigen) {
                    Map<String, String> campos = new HashMap<>();
                    while (p.nextToken() == JsonToken.FIELD_NAME) {
                        String campo = p.currentName();
                        p.nextToken();
                        campos.put(campo, p.getValueAsString());
                        p.skipChildren();
                    }
                    return new OrigenPlantillaResponse(
                            campos.get("proyecto"), campos.get("proceso"), campos.get("apu"));
                }
                p.skipChildren();
            }
            return null;
        } catch (IOException e) {
            return null; // Mostrar la lista no depende de que el origen se entienda.
        }
    }

    public static OrigenPlantillaResponse de(PlantillaApu plantilla) {
        return de(plantilla.snapshotSecciones);
    }
}
