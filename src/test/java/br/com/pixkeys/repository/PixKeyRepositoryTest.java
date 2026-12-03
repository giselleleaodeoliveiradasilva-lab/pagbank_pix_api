package br.com.pixkeys.repository;

import br.com.pixkeys.entity.PixKey;
import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.enums.PixKeyType;
import br.com.pixkeys.support.PostgresContainerConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresContainerConfig.class)
@ActiveProfiles("test")
class PixKeyRepositoryTest {

    private static final String EMAIL = "ana@exemplo.com";

    @Autowired
    private PixKeyRepository repository;

    @Autowired
    private TestEntityManager em;

    @Nested
    @DisplayName("mapeamento e ciclo de vida")
    class Mapping {

        @Test
        @DisplayName("persistir gera id e createdAt, e mantém a chave ATIVA")
        void persistGeneratesIdAndAudit() {
            PixKey saved = repository.saveAndFlush(PixKey.create(PixKeyType.CPF, VALID_CPF));

            assertThat(saved.getId()).isNotNull();
            assertThat(saved.getCreatedAt()).isNotNull();
            assertThat(saved.getStatus()).isEqualTo(PixKeyStatus.ACTIVE);
            assertThat(saved.getInactivatedAt()).isNull();
        }

        @Test
        @DisplayName("inativação é gravada pelo dirty checking, sem chamar save")
        void inactivationIsPersistedByDirtyChecking() {
            PixKey saved = repository.saveAndFlush(PixKey.create(PixKeyType.EMAIL, EMAIL));
            em.clear();

            PixKey managed = repository.findById(saved.getId()).orElseThrow();
            managed.inactivate();
            em.flush();
            em.clear();

            PixKey reloaded = repository.findById(saved.getId()).orElseThrow();
            assertThat(reloaded.getStatus()).isEqualTo(PixKeyStatus.INACTIVE);
            assertThat(reloaded.getInactivatedAt()).isNotNull();
        }

        @Test
        @DisplayName("keyValue é imutável depois de persistido (updatable = false)")
        void keyValueIsNotUpdatable() {
            PixKey saved = repository.saveAndFlush(PixKey.create(PixKeyType.EMAIL, EMAIL));

            ReflectionTestUtils.setField(saved, "keyValue", "outro@exemplo.com");
            em.flush();
            em.clear();

            assertThat(repository.findById(saved.getId()).orElseThrow().getKeyValue()).isEqualTo(EMAIL);
        }
    }

    @Nested
    @DisplayName("unicidade e concorrência")
    class Constraints {

        @Test
        @DisplayName("a constraint única barra o mesmo keyValue")
        void uniqueConstraintRejectsDuplicates() {
            repository.saveAndFlush(PixKey.create(PixKeyType.CPF, VALID_CPF));

            assertThatThrownBy(() -> repository.saveAndFlush(PixKey.create(PixKeyType.CPF, VALID_CPF)))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        @ExtendWith(OutputCaptureExtension.class)
        @DisplayName("violação da constraint única não grava o valor da chave no log")
        void uniqueViolationDoesNotLogKeyValue(CapturedOutput output) {
            repository.saveAndFlush(PixKey.create(PixKeyType.CPF, VALID_CPF));

            assertThatThrownBy(() -> repository.saveAndFlush(PixKey.create(PixKeyType.CPF, VALID_CPF)))
                    .isInstanceOf(DataIntegrityViolationException.class);

            assertThat(output.getAll()).doesNotContain(VALID_CPF);
        }

        @Test
        @DisplayName("@Version: atualização com dados desatualizados é rejeitada (lost update)")
        void staleUpdateIsRejected() {
            PixKey saved = repository.saveAndFlush(PixKey.create(PixKeyType.CPF, VALID_CPF));
            em.clear();

            // "Requisição A" lê a chave e fica com a cópia antiga
            PixKey stale = repository.findById(saved.getId()).orElseThrow();
            em.detach(stale);

            // "Requisição B" lê, inativa e grava primeiro
            PixKey fresh = repository.findById(saved.getId()).orElseThrow();
            fresh.inactivate();
            repository.saveAndFlush(fresh);
            em.clear();

            // "Requisição A" tenta gravar em cima da versão antiga
            stale.inactivate();
            assertThatThrownBy(() -> repository.saveAndFlush(stale))
                    .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        }
    }

    @Nested
    @DisplayName("consultas derivadas")
    class Queries {

        @Test
        void findByKeyValueFindsExistingKey() {
            PixKey saved = repository.saveAndFlush(PixKey.create(PixKeyType.EMAIL, EMAIL));

            assertThat(repository.findByKeyValue(EMAIL))
                    .get().extracting(PixKey::getId).isEqualTo(saved.getId());
        }

        @Test
        void findByKeyValueReturnsEmptyWhenMissing() {
            assertThat(repository.findByKeyValue("nao@existe.com")).isEmpty();
        }

        @Test
        void existsByKeyValue() {
            repository.saveAndFlush(PixKey.create(PixKeyType.CPF, VALID_CPF));

            assertThat(repository.existsByKeyValue(VALID_CPF)).isTrue();
            assertThat(repository.existsByKeyValue("11144477735")).isFalse();
        }

        @Test
        @DisplayName("findByStatus filtra e pagina")
        void findByStatusFiltersAndPaginates() {
            repository.save(PixKey.create(PixKeyType.CPF, VALID_CPF));
            repository.save(PixKey.create(PixKeyType.EMAIL, EMAIL));
            PixKey inactive = PixKey.create(PixKeyType.PHONE, "+5521987654321");
            inactive.inactivate();
            repository.saveAndFlush(inactive);

            Page<PixKey> activePage = repository.findByStatus(PixKeyStatus.ACTIVE, PageRequest.of(0, 1));
            Page<PixKey> inactivePage = repository.findByStatus(PixKeyStatus.INACTIVE, PageRequest.of(0, 10));

            assertThat(activePage.getTotalElements()).isEqualTo(2);
            assertThat(activePage.getTotalPages()).isEqualTo(2);
            assertThat(activePage.getContent()).hasSize(1);
            assertThat(inactivePage.getContent()).singleElement()
                    .extracting(PixKey::getKeyType).isEqualTo(PixKeyType.PHONE);
        }
    }
}