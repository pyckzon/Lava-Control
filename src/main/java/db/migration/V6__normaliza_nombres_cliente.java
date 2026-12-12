package db.migration;

import com.lavacontrol.clientes.ReparadorNombreNormalizado;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * V6 (ADR-048): recalcula {@code nombre_normalizado} de todas las filas de
 * {@code cliente} con la misma regla que la aplicación.
 *
 * <p>El {@code UPDATE} de {@code V5} usó {@code lower()} de SQLite, que no
 * quita acentos: "María Fernanda" quedaba como "maría fernanda" y la búsqueda
 * del mostrador (sin acentos, en minúsculas) no la encontraba. Esta migración
 * delega en {@link ReparadorNombreNormalizado}, que es idempotente: solo toca
 * las filas cuyo valor difiere.</p>
 *
 * <p>Es una migración Java, así que su checksum es {@code null} en
 * {@code flyway_schema_history}: no hay archivo SQL que validar.</p>
 */
public class V6__normaliza_nombres_cliente extends BaseJavaMigration {

	@Override
	public void migrate(Context context) throws Exception {
		new ReparadorNombreNormalizado().reparar(context.getConnection());
	}

}
