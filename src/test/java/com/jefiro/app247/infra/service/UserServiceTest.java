package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.Condominio;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.dto.OrderDTO;
import com.jefiro.app247.domain.model.dto.UserRequestDTO;
import com.jefiro.app247.domain.model.dto.UserUpdate;
import com.jefiro.app247.domain.model.dto.ValidateEmailRequest;
import com.jefiro.app247.domain.model.dto.auth.AuthDTO;
import com.jefiro.app247.domain.model.dto.auth.ChangePasswordRequest;
import com.jefiro.app247.infra.event.UserCreatedEvent;
import com.jefiro.app247.infra.exception.ApiBusinessException;
import com.jefiro.app247.infra.exception.ExpiredCodeException;
import com.jefiro.app247.infra.exception.InvalidCodeException;
import com.jefiro.app247.infra.exception.InvalidPasswordException;
import com.jefiro.app247.infra.exception.UserNotFoundException;
import com.jefiro.app247.infra.repository.CondominioRepository;
import com.jefiro.app247.infra.repository.OrderRepository;
import com.jefiro.app247.infra.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Regras do {@link UserService} não cobertas por {@code LoginUnitTest} (login) e {@code UsuarioUnitTest}
 * (cadastro de gestor, CPF duplicado, desativação).
 */
@ExtendWith(MockitoExtension.class)
class UserServiceTest {
    private static final String EMPRESA_ID = "empresa-a";

    @Mock RedisTemplate<String, Object> redisTemplate;
    @Mock ValueOperations<String, Object> valueOps;
    @Mock ListOperations<String, Object> listOps;
    @Mock UserRepository repository;
    @Mock OrderRepository orderRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock AuthenticationManager authenticationManager;
    @Mock TokenService tokenService;
    @Mock ApplicationEventPublisher publisher;
    @Mock ObjectStorageService objectStorageService;
    @Mock CondominioRepository condominioRepository;
    @Mock EmpresaService empresaService;
    @Mock CpfService cpfService;

    @Spy CustomerIdentityHashService hashes = new CustomerIdentityHashService("segredo-de-teste-com-32-caracteres!!");
    @InjectMocks UserService userService;

    @AfterEach
    void limparContexto() {
        EmpresaContext.clear();
    }

    @Test
    @DisplayName("getUser com ID inexistente lança UserNotFoundException")
    void getUserInexistente() {
        when(repository.findById("nao-existe")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getUser("nao-existe")).isInstanceOf(UserNotFoundException.class);
    }

    @Test
    @DisplayName("Login com CPF inválido é recusado antes de autenticar")
    void loginComCpfInvalido() {
        when(cpfService.requireValid("123")).thenThrow(
                new ApiBusinessException(HttpStatus.BAD_REQUEST, "INVALID_CPF", "Confira o CPF informado."));

        assertThatThrownBy(() -> userService.login(new AuthDTO("123", "segredo")))
                .isInstanceOf(ApiBusinessException.class)
                .extracting(e -> ((ApiBusinessException) e).getCode()).isEqualTo("INVALID_CPF");
        verifyNoInteractions(authenticationManager, tokenService);
    }

    @Nested
    @DisplayName("cadastrar")
    class Cadastrar {
        @Test
        @DisplayName("Usa a Empresa do contexto, força papel USER, criptografa a senha e publica o evento")
        void cadastraNaEmpresaDoContexto() {
            EmpresaContext.set(EMPRESA_ID);
            Empresa empresa = Empresa.builder().id(EMPRESA_ID).build();
            when(empresaService.getEmpresa(EMPRESA_ID)).thenReturn(empresa);
            when(repository.existsByCpf("52998224725")).thenReturn(false);
            when(passwordEncoder.encode("segredo")).thenReturn("hash-bcrypt");
            when(repository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

            // Mesmo pedindo ADMIN no corpo, o cadastro público cria USER.
            userService.cadastrar(new UserRequestDTO("Ana", "Lima", "ana@example.com", "segredo",
                    "52998224725", "75988887777", null, RoleUser.ADMIN));

            ArgumentCaptor<User> salvo = ArgumentCaptor.forClass(User.class);
            verify(repository).save(salvo.capture());
            assertThat(salvo.getValue().getRole()).isEqualTo(RoleUser.USER);
            assertThat(salvo.getValue().getEmpresa()).isSameAs(empresa);
            assertThat(salvo.getValue().getSenha()).isEqualTo("hash-bcrypt");
            assertThat(salvo.getValue().getEmailVerificado()).isFalse();
            ArgumentCaptor<UserCreatedEvent> evento = ArgumentCaptor.forClass(UserCreatedEvent.class);
            verify(publisher).publishEvent(evento.capture());
            assertThat(evento.getValue()).isNotNull();
        }

        @Test
        @DisplayName("Sem Empresa no contexto, nada é cadastrado")
        void semEmpresaNoContexto() {
            assertThatThrownBy(() -> userService.cadastrar(new UserRequestDTO("Ana", "Lima", "ana@example.com",
                    "segredo", "52998224725", null, null, null))).isInstanceOf(RuntimeException.class);
            verify(repository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("alterarSenha")
    class AlterarSenha {
        @Test
        @DisplayName("Senha atual incorreta é recusada e nada é salvo")
        void senhaAtualIncorreta() {
            User user = usuario(RoleUser.USER);
            when(passwordEncoder.matches("errada", "hash")).thenReturn(false);

            assertThatThrownBy(() -> userService.alterarSenha(user,
                    new ChangePasswordRequest("u1", "errada", "novaSenha123")))
                    .isInstanceOf(InvalidPasswordException.class);
            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("Nova senha igual à atual é recusada com PASSWORD_UNCHANGED")
        void novaIgualAtual() {
            User user = usuario(RoleUser.USER);
            when(passwordEncoder.matches("mesma1234", "hash")).thenReturn(true);

            assertThatThrownBy(() -> userService.alterarSenha(user,
                    new ChangePasswordRequest("u1", "mesma1234", "mesma1234")))
                    .isInstanceOf(ApiBusinessException.class)
                    .extracting(e -> ((ApiBusinessException) e).getCode()).isEqualTo("PASSWORD_UNCHANGED");
            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("Senha correta e diferente grava o novo hash")
        void trocaSenha() {
            User user = usuario(RoleUser.USER);
            when(passwordEncoder.matches("antiga123", "hash")).thenReturn(true);
            when(passwordEncoder.encode("novaSenha123")).thenReturn("hash-novo");

            userService.alterarSenha(user, new ChangePasswordRequest("u1", "antiga123", "novaSenha123"));

            assertThat(user.getSenha()).isEqualTo("hash-novo");
            verify(repository).save(user);
        }
    }

    @Nested
    @DisplayName("atualizarUsuario")
    class AtualizarUsuario {
        @Test
        @DisplayName("GERENTE não altera ADMIN")
        void gerenteNaoAlteraAdmin() {
            User gerente = usuario("g1", RoleUser.GERENTE);
            User admin = usuario("a1", RoleUser.ADMIN);

            assertThatThrownBy(() -> userService.atualizarUsuario(gerente, admin,
                    new UserUpdate("Novo", null, null, null, null, null)))
                    .isInstanceOf(ApiBusinessException.class)
                    .satisfies(e -> {
                        assertThat(((ApiBusinessException) e).getCode()).isEqualTo("USER_MANAGEMENT_FORBIDDEN");
                        assertThat(((ApiBusinessException) e).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    });
            assertThat(admin.getNome()).isEqualTo("Pessoa");
            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("Gestor não troca o e-mail de outra pessoa (evita tomada de conta pela recuperação de senha)")
        void gestorNaoTrocaEmailDeTerceiro() {
            User admin = usuario("a1", RoleUser.ADMIN);
            User alvo = usuario("u1", RoleUser.USER);

            assertThatThrownBy(() -> userService.atualizarUsuario(admin, alvo,
                    new UserUpdate(null, null, "atacante@example.com", null, null, null)))
                    .isInstanceOf(ApiBusinessException.class)
                    .extracting(e -> ((ApiBusinessException) e).getCode()).isEqualTo("EMAIL_CHANGE_SELF_ONLY");
            assertThat(alvo.getEmail()).isEqualTo("p@example.com");
            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("Gestor reenviando o mesmo e-mail do terceiro (com maiúsculas/espaços) não é tratado como troca")
        void mesmoEmailDeTerceiroNaoEhTroca() {
            User admin = usuario("a1", RoleUser.ADMIN);
            User alvo = usuario("u1", RoleUser.USER);
            alvo.setEmailVerificado(true);

            userService.atualizarUsuario(admin, alvo, new UserUpdate("Novo", null, " P@Example.com ", null, null, null));

            assertThat(alvo.getNome()).isEqualTo("Novo");
            assertThat(alvo.getEmailVerificado()).isTrue();
            verify(repository, never()).existsByEmailIgnoreCase(anyString());
        }

        @Test
        @DisplayName("Próprio usuário troca o e-mail: normaliza e volta a exigir verificação")
        void proprioTrocaEmail() {
            User user = usuario("u1", RoleUser.USER);
            user.setEmailVerificado(true);
            when(repository.existsByEmailIgnoreCase("novo@example.com")).thenReturn(false);

            userService.atualizarUsuario(user, user, new UserUpdate(null, null, "  Novo@Example.COM ", null, null, null));

            assertThat(user.getEmail()).isEqualTo("novo@example.com");
            assertThat(user.getEmailVerificado()).isFalse();
            verify(repository).save(user);
        }

        @Test
        @DisplayName("E-mail já usado por outra conta é recusado com 409")
        void emailJaCadastrado() {
            User user = usuario("u1", RoleUser.USER);
            when(repository.existsByEmailIgnoreCase("outro@example.com")).thenReturn(true);

            assertThatThrownBy(() -> userService.atualizarUsuario(user, user,
                    new UserUpdate(null, null, "outro@example.com", null, null, null)))
                    .isInstanceOf(ApiBusinessException.class)
                    .satisfies(e -> {
                        assertThat(((ApiBusinessException) e).getCode()).isEqualTo("EMAIL_ALREADY_REGISTERED");
                        assertThat(((ApiBusinessException) e).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    });
            assertThat(user.getEmail()).isEqualTo("p@example.com");
        }

        @Test
        @DisplayName("Nome e sobrenome são aparados e o telefone fica só com dígitos")
        void normalizaCampos() {
            User user = usuario("u1", RoleUser.USER);

            userService.atualizarUsuario(user, user,
                    new UserUpdate("  Maria ", " Silva  ", null, "(75) 99999-1234", null, null));

            assertThat(user.getNome()).isEqualTo("Maria");
            assertThat(user.getSobrenome()).isEqualTo("Silva");
            assertThat(user.getTelefone()).isEqualTo("75999991234");
            assertThat(user.getUpdatedAt()).isNotNull();
        }

        @Test
        @DisplayName("Gestor não desativa a própria conta: 'ativo' é ignorado em si mesmo")
        void gestorNaoSeDesativa() {
            User admin = usuario("a1", RoleUser.ADMIN);

            userService.atualizarUsuario(admin, admin, new UserUpdate(null, null, null, null, false, null));

            assertThat(admin.getAtivo()).isTrue();
        }

        @Test
        @DisplayName("Gestor move usuário para Condomínio da própria Empresa")
        void gestorTrocaCondominio() {
            EmpresaContext.set(EMPRESA_ID);
            User admin = usuario("a1", RoleUser.ADMIN);
            User alvo = usuario("u1", RoleUser.USER);
            Condominio condominio = new Condominio();
            when(condominioRepository.findByIdCondominioAndEmpresaId("c1", EMPRESA_ID))
                    .thenReturn(Optional.of(condominio));

            userService.atualizarUsuario(admin, alvo, new UserUpdate(null, null, null, null, null, "c1"));

            assertThat(alvo.getCondominio()).isSameAs(condominio);
        }

        @Test
        @DisplayName("Condomínio de outra Empresa não é encontrado e nada é salvo")
        void condominioDeOutraEmpresa() {
            EmpresaContext.set(EMPRESA_ID);
            User admin = usuario("a1", RoleUser.ADMIN);
            User alvo = usuario("u1", RoleUser.USER);
            when(condominioRepository.findByIdCondominioAndEmpresaId("c-outra", EMPRESA_ID))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> userService.atualizarUsuario(admin, alvo,
                    new UserUpdate(null, null, null, null, null, "c-outra")))
                    .isInstanceOf(NoSuchElementException.class);
            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("Usuário comum não troca o próprio Condomínio")
        void usuarioComumNaoTrocaCondominio() {
            User user = usuario("u1", RoleUser.USER);

            userService.atualizarUsuario(user, user, new UserUpdate(null, null, null, null, null, "c1"));

            assertThat(user.getCondominio()).isNull();
            verifyNoInteractions(condominioRepository);
        }
    }

    @Nested
    @DisplayName("getOrderByUser")
    class GetOrderByUser {
        @Test
        @DisplayName("Usuário sem Empresa recebe página vazia, sem consultar o banco")
        void semEmpresa() {
            User user = usuario("u1", RoleUser.USER);

            Page<OrderDTO> page = userService.getOrderByUser(user, PageRequest.of(0, 10));

            assertThat(page).isEmpty();
            verifyNoInteractions(orderRepository);
        }

        @Test
        @DisplayName("Consulta pelo usuário e pela Empresa dele, limitando o tamanho da página")
        void filtraPorUsuarioEEmpresa() {
            User user = usuario("u1", RoleUser.USER);
            user.setEmpresa(Empresa.builder().id(EMPRESA_ID).build());
            when(orderRepository.findOrderDtosByUserAndEmpresa(eq("u1"), eq(EMPRESA_ID), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of()));

            userService.getOrderByUser(user, PageRequest.of(0, 10_000, Sort.by("createdAt")));

            ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
            verify(orderRepository).findOrderDtosByUserAndEmpresa(eq("u1"), eq(EMPRESA_ID), pageable.capture());
            assertThat(pageable.getValue().getPageSize()).isLessThan(10_000);
        }

        @Test
        @DisplayName("Ordenação fora da lista permitida é recusada")
        void ordenacaoInvalida() {
            User user = usuario("u1", RoleUser.USER);
            user.setEmpresa(Empresa.builder().id(EMPRESA_ID).build());

            assertThatThrownBy(() -> userService.getOrderByUser(user, PageRequest.of(0, 10, Sort.by("user.cpf"))))
                    .isInstanceOf(IllegalArgumentException.class);
            verifyNoInteractions(orderRepository);
        }
    }

    @Test
    @DisplayName("salvarFoto envia para a pasta do usuário e apaga a foto anterior só depois do commit")
    void salvarFoto() {
        User user = usuario("u1", RoleUser.USER);
        user.setFotoPerfil("https://storage/antiga.png");
        MockMultipartFile file = new MockMultipartFile("file", "foto.png", "image/png", new byte[]{1, 2, 3});
        when(objectStorageService.uploadImage(file, "usuarios/u1")).thenReturn("https://storage/nova.png");

        assertThat(userService.salvarFoto(file, user)).isTrue();

        assertThat(user.getFotoPerfil()).isEqualTo("https://storage/nova.png");
        verify(repository).save(user);
        verify(objectStorageService).deleteAfterCommit("https://storage/antiga.png");
    }

    @Nested
    @DisplayName("Código de verificação de e-mail")
    class CodigoEmail {
        private String key(String email) {
            return "app247:email-code:" + hashes.hash("email-code-key", email);
        }

        private String hash(String email, String code) {
            return hashes.hash("email-code", email + "|" + code);
        }

        @Test
        @DisplayName("sendCode gera 6 dígitos, enfileira o envio e guarda só o HMAC do código por 15 minutos")
        void enviaCodigo() {
            when(redisTemplate.opsForList()).thenReturn(listOps);
            when(redisTemplate.opsForValue()).thenReturn(valueOps);
            ValidateEmailRequest request = new ValidateEmailRequest("Ana@Example.com", "Ana", null);

            userService.sendCode(request);

            assertThat(request.getCode()).matches("\\d{6}");
            verify(listOps).leftPush("email_validation_queue", request);
            verify(valueOps).set(key("ana@example.com"), hash("ana@example.com", request.getCode()), Duration.ofMinutes(15));
            assertThat(key("ana@example.com")).doesNotContain("ana@example.com");
        }

        @Test
        @DisplayName("Código expirado (ausente no Redis) é recusado")
        void codigoExpirado() {
            when(redisTemplate.opsForValue()).thenReturn(valueOps);
            when(valueOps.get(key("ana@example.com"))).thenReturn(null);

            assertThatThrownBy(() -> userService.verificarCode(
                    new ValidateEmailRequest("ana@example.com", null, "123456")))
                    .isInstanceOf(ExpiredCodeException.class);
            verifyNoInteractions(repository);
        }

        @Test
        @DisplayName("Código errado é recusado e continua valendo no Redis")
        void codigoInvalido() {
            when(redisTemplate.opsForValue()).thenReturn(valueOps);
            String errado = hash("ana@example.com", "654321");
            when(valueOps.get(key("ana@example.com"))).thenReturn(errado);

            assertThatThrownBy(() -> userService.verificarCode(
                    new ValidateEmailRequest("ana@example.com", null, "123456")))
                    .isInstanceOf(InvalidCodeException.class);
            verify(redisTemplate, never()).delete(anyString());
            verifyNoInteractions(repository);
        }

        @Test
        @DisplayName("Código certo marca o e-mail como verificado e é consumido (uso único), ignorando maiúsculas")
        void codigoValido() {
            User user = usuario("u1", RoleUser.USER);
            when(redisTemplate.opsForValue()).thenReturn(valueOps);
            String certo = hash("p@example.com", "123456");
            String chave = key("p@example.com");
            when(valueOps.get(chave)).thenReturn(certo);
            when(redisTemplate.delete(chave)).thenReturn(true);
            when(repository.findByEmail("p@example.com")).thenReturn(Optional.of(user));

            userService.verificarCode(new ValidateEmailRequest(" P@Example.com ", null, "123456"));

            assertThat(user.getEmailVerificado()).isTrue();
            verify(redisTemplate).delete(key("p@example.com"));
            verify(repository).save(user);
        }

        @Test
        @DisplayName("Código consumido por outra requisição entre o GET e o DELETE não verifica duas vezes")
        void codigoConsumidoEmParalelo() {
            when(redisTemplate.opsForValue()).thenReturn(valueOps);
            String certo = hash("p@example.com", "123456");
            String chave = key("p@example.com");
            when(valueOps.get(chave)).thenReturn(certo);
            when(redisTemplate.delete(chave)).thenReturn(false);

            assertThatThrownBy(() -> userService.verificarCode(
                    new ValidateEmailRequest("p@example.com", null, "123456")))
                    .isInstanceOf(ExpiredCodeException.class);
            verifyNoInteractions(repository);
        }

        @Test
        @DisplayName("invalidarCode apaga o código do e-mail normalizado")
        void invalidaCodigo() {
            userService.invalidarCode("ANA@example.com");

            verify(redisTemplate).delete(key("ana@example.com"));
        }
    }

    private static User usuario(RoleUser role) {
        return usuario(null, role);
    }

    private static User usuario(String id, RoleUser role) {
        return User.builder().idUser(id).nome("Pessoa").cpf("11144477735").email("p@example.com")
                .senha("hash").ativo(true).emailVerificado(false).role(role).build();
    }
}
