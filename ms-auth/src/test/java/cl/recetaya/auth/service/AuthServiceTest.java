package cl.recetaya.auth.service;

import cl.recetaya.auth.dto.AuthResponse;
import cl.recetaya.auth.dto.LoginRequest;
import cl.recetaya.auth.dto.RegistroRequest;
import cl.recetaya.auth.exception.CredencialesInvalidasException;
import cl.recetaya.auth.exception.UsuarioDuplicadoException;
import cl.recetaya.auth.model.Rol;
import cl.recetaya.auth.model.Usuario;
import cl.recetaya.auth.repository.UsuarioRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock UsuarioRepository repo;
    @Mock PasswordEncoder encoder;
    @Mock JwtService jwt;
    @InjectMocks AuthService service;

    @Test
    void registrarGuardaPasswordCifradaYDevuelveToken() {
        when(repo.existsByUsername("dr.perez")).thenReturn(false);
        when(encoder.encode("123")).thenReturn("HASH");
        when(jwt.generarToken("dr.perez", "MEDICO")).thenReturn("TOKEN");

        AuthResponse resp = service.registrar(new RegistroRequest("dr.perez", "123", "Dr. Pérez", "medico"));

        ArgumentCaptor<Usuario> captor = ArgumentCaptor.forClass(Usuario.class);
        verify(repo).save(captor.capture());
        assertThat(captor.getValue().getPassword()).isEqualTo("HASH");
        assertThat(captor.getValue().getRol()).isEqualTo(Rol.MEDICO);
        assertThat(resp.token()).isEqualTo("TOKEN");
        assertThat(resp.rol()).isEqualTo("MEDICO");
    }

    @Test
    void registrarUsuarioDuplicadoFalla() {
        when(repo.existsByUsername("dr.perez")).thenReturn(true);
        assertThatThrownBy(() -> service.registrar(new RegistroRequest("dr.perez", "123", "Dr. Pérez", "MEDICO")))
                .isInstanceOf(UsuarioDuplicadoException.class);
        verify(repo, never()).save(any());
    }

    @Test
    void loginConPasswordIncorrectaFalla() {
        Usuario u = usuario();
        when(repo.findByUsername("dr.perez")).thenReturn(Optional.of(u));
        when(encoder.matches("mala", "HASH")).thenReturn(false);
        assertThatThrownBy(() -> service.login(new LoginRequest("dr.perez", "mala")))
                .isInstanceOf(CredencialesInvalidasException.class);
    }

    @Test
    void loginCorrectoDevuelveToken() {
        Usuario u = usuario();
        when(repo.findByUsername("dr.perez")).thenReturn(Optional.of(u));
        when(encoder.matches("123", "HASH")).thenReturn(true);
        when(jwt.generarToken("dr.perez", "MEDICO")).thenReturn("TOKEN");
        assertThat(service.login(new LoginRequest("dr.perez", "123")).token()).isEqualTo("TOKEN");
    }

    private Usuario usuario() {
        Usuario u = new Usuario();
        u.setUsername("dr.perez");
        u.setPassword("HASH");
        u.setNombreCompleto("Dr. Pérez");
        u.setRol(Rol.MEDICO);
        return u;
    }
}
