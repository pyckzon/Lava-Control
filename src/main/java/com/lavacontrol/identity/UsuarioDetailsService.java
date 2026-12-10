package com.lavacontrol.identity;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Carga el usuario para el login. Solo los usuarios activos existen para
 * Spring Security: un usuario desactivado produce exactamente el mismo error
 * que uno inexistente, para no revelar si la cuenta existe (spec §12).
 */
@Service
public class UsuarioDetailsService implements UserDetailsService {

	static final String MENSAJE_LOGIN_FALLIDO = "Usuario o contraseña incorrectos.";

	private final UsuarioRepository usuarios;

	public UsuarioDetailsService(UsuarioRepository usuarios) {
		this.usuarios = usuarios;
	}

	@Override
	public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
		Usuario usuario = usuarios.porUsername(username)
			.filter(Usuario::activo)
			.orElseThrow(() -> new UsernameNotFoundException(MENSAJE_LOGIN_FALLIDO));

		return User.withUsername(usuario.username())
			.password(usuario.passwordHash())
			.authorities(new SimpleGrantedAuthority(usuario.rol().autoridad()))
			.build();
	}

}
