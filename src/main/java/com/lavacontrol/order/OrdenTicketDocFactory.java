package com.lavacontrol.order;

import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.clientes.Cliente;
import com.lavacontrol.clientes.ClienteService;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.negocio.DatosNegocio;
import com.lavacontrol.negocio.NegocioService;
import com.lavacontrol.shared.LavaBusinessProperties;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.web.Formato;
import com.lavacontrol.ticket.TicketDoc;
import com.lavacontrol.ticket.TicketDocuments;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Construye el {@link TicketDoc} de una orden <strong>persistida</strong>
 * (spec §11.3): la cola lo pide por folio a través de
 * {@link TicketDocuments} —interfaz del módulo {@code ticket}—, así que
 * {@code ticket} nunca depende de {@code order} ni consulta la base para
 * armar el documento (spec §2).
 *
 * <p>Aquí sí se leen orden, cliente, negocio, operador y catálogo, y todos
 * los importes salen ya formateados con {@link Formato}: cálculo cero, el
 * dominio ya guardó los centavos.</p>
 */
@Component
public class OrdenTicketDocFactory implements TicketDocuments {

	private static final Formato FORMATO = new Formato();

	private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

	/** Códigos y variantes del planchado para el detalle de comisión (§5.8). */
	private static final String CODIGO_PLANCHADO = "PLANCHADO";
	private static final String CODIGO_PLANCHADO_ESPECIAL = "PLANCHADO_ESPECIAL";
	private static final String VARIANTE_GRANDE = "Grande";
	private static final String VARIANTE_EXTRA_GRANDE = "Extra-grande";

	private final OrdenRepository ordenes;
	private final ClienteService clientes;
	private final CatalogoService catalogo;
	private final NegocioService negocio;
	private final UsuarioRepository usuarios;
	private final LavaBusinessProperties configuracion;

	public OrdenTicketDocFactory(OrdenRepository ordenes, ClienteService clientes,
			CatalogoService catalogo, NegocioService negocio, UsuarioRepository usuarios,
			LavaBusinessProperties configuracion) {
		this.ordenes = Objects.requireNonNull(ordenes, "el repositorio no puede ser nulo");
		this.clientes = Objects.requireNonNull(clientes, "el servicio de clientes no puede ser nulo");
		this.catalogo = Objects.requireNonNull(catalogo, "el catálogo no puede ser nulo");
		this.negocio = Objects.requireNonNull(negocio, "el negocio no puede ser nulo");
		this.usuarios = Objects.requireNonNull(usuarios, "el repositorio de usuarios no puede ser nulo");
		this.configuracion = Objects.requireNonNull(configuracion,
				"la configuración no puede ser nula");
	}

	@Override
	public TicketDoc documentoPorFolio(String folio) {
		Orden orden = ordenes.porFolio(folio)
			.orElseThrow(() -> new NoEncontradoException("Orden no encontrada."));
		Cliente cliente = clientes.porId(orden.clienteId());
		Usuario operador = usuarios.porId(orden.creadoPor())
			.orElseThrow(() -> new NoEncontradoException(
					"El usuario que creó la orden ya no existe."));
		// La identidad vive en la tabla negocio (ADR-045); antes del setup,
		// efectivo() devuelve el respaldo neutro de configuración.
		DatosNegocio datos = negocio.efectivo();
		ZoneId zona = configuracion.zona();

		return new TicketDoc(orden.folio(), FECHA.format(orden.creadoAt().atZone(zona)),
				HORA.format(orden.creadoAt().atZone(zona)),
				orden.fechaEntregaEstimada() == null ? null
						: FECHA.format(orden.fechaEntregaEstimada()),
				new TicketDoc.Negocio(datos.nombre(), datos.direccion(), datos.telefono(),
						datos.lema()),
				cliente.nombre(), cliente.telefono(), cliente.direccion(), operador.nombre(),
				orden.estado().etiqueta(), lineasDe(orden),
				FORMATO.pesos(orden.total().centavos()), FORMATO.pesos(orden.iva().centavos()),
				orden.domicilio().centavos(), orden.notas(), planchadoDe(orden), null, 0,
				orden.anticipo().centavos(), orden.saldo().centavos(),
				orden.ahorro().centavos());
	}

	/**
	 * El folio de una orden por su id (ADR-053): la cola lo pide por esta
	 * vía para no leer ella la tabla {@code orden}.
	 */
	@Override
	public Optional<String> folioDe(long ordenId) {
		return ordenes.folioDe(ordenId);
	}

	/**
	 * Las líneas con su cantidad de ticket: kg del peso facturable si la
	 * línea pesa —lo que se cobró, igual que en el detalle— y si no
	 * {@code × N}; el secado «por pesar en seco» muestra «Por pesar» en
	 * cantidad e importe (ADR-056). El subtotal ya viene formateado;
	 * {@code CANASTA} no lo imprimirá (spec §11.1).
	 */
	private static List<TicketDoc.Linea> lineasDe(Orden orden) {
		List<TicketDoc.Linea> lineas = new ArrayList<>(orden.items().size());
		for (OrdenItem item : orden.items()) {
			lineas.add(new TicketDoc.Linea(item.descripcion(), cantidadDe(item),
					porPesar(item) ? "Por pesar" : FORMATO.pesos(item.subtotal().centavos())));
		}
		return lineas;
	}

	private static String cantidadDe(OrdenItem item) {
		if (porPesar(item)) {
			return "Por pesar";
		}
		if (item.pesoFacturable().gramos() > 0) {
			return FORMATO.kilogramos(item.pesoFacturable().gramos());
		}
		if (item.cantidad() > 0) {
			return "× " + item.cantidad();
		}
		return null;
	}

	/**
	 * Secado «por pesar en seco» (ADR-056): es la <strong>única</strong>
	 * línea que puede persistir con peso 0 y subtotal 0 —el resto de los
	 * tipos los rechaza la calculadora—, así que ese par identifica la línea
	 * pendiente de la báscula.
	 */
	private static boolean porPesar(OrdenItem item) {
		return item.peso().esCero() && item.subtotal().centavos() == 0;
	}

	/**
	 * Piezas de planchado por categoría para el control de comisión (plan
	 * §5.8): Normal y Grande por su variante; Extra-grande cuenta como
	 * especial, porque V7 la pasó al servicio especial (ADR-049). El
	 * especial es el servicio {@code PLANCHADO_ESPECIAL}.
	 */
	private TicketDoc.Planchado planchadoDe(Orden orden) {
		Map<Long, Servicio> porId = new LinkedHashMap<>();
		for (Servicio servicio : catalogo.todos()) {
			porId.put(servicio.id(), servicio);
		}
		int normal = 0;
		int grande = 0;
		int especial = 0;
		for (OrdenItem item : orden.items()) {
			Servicio servicio = porId.get(item.servicioId());
			if (servicio == null) {
				continue;
			}
			if (CODIGO_PLANCHADO_ESPECIAL.equals(servicio.codigo())) {
				especial += item.cantidad();
			}
			else if (CODIGO_PLANCHADO.equals(servicio.codigo())) {
				String variante = nombreVariante(servicio, item.varianteId());
				if (VARIANTE_GRANDE.equals(variante)) {
					grande += item.cantidad();
				}
				else if (VARIANTE_EXTRA_GRANDE.equals(variante)) {
					especial += item.cantidad();
				}
				else {
					normal += item.cantidad();
				}
			}
		}
		return new TicketDoc.Planchado(normal, grande, especial);
	}

	private static String nombreVariante(Servicio servicio, Long varianteId) {
		if (varianteId == null) {
			return "";
		}
		return servicio.variantes().stream()
			.filter(variante -> variante.id() == varianteId)
			.map(variante -> variante.nombre())
			.findFirst()
			.orElse("");
	}

}
