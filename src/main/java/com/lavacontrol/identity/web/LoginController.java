package com.lavacontrol.identity.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Pantalla de acceso. Los mensajes dependen de la query string que manda
 * Spring Security: {@code ?error} (credenciales o usuario desactivado, con el
 * mismo texto para no revelar si la cuenta existe), {@code ?expired},
 * {@code ?csrf} (token inválido de otra sesión, ADR-059), {@code ?logout} y
 * {@code ?setup=ok}.
 */
@Controller
public class LoginController {

	@GetMapping("/login")
	public String login(
			@RequestParam(name = "error", required = false) String error,
			@RequestParam(name = "expired", required = false) String expired,
			@RequestParam(name = "csrf", required = false) String csrf,
			@RequestParam(name = "logout", required = false) String logout,
			@RequestParam(name = "setup", required = false) String setup,
			Model modelo) {
		modelo.addAttribute("conError", error != null);
		modelo.addAttribute("conExpirada", expired != null);
		modelo.addAttribute("conCaducada", csrf != null);
		modelo.addAttribute("conCierre", logout != null);
		modelo.addAttribute("setupOk", "ok".equals(setup));
		return "login";
	}

}
