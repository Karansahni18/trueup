package com.karan.trueup.ledger;

import com.karan.trueup.common.exception.BadRequestException;
import com.karan.trueup.common.exception.ConflictException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock
    AccountRepository accountRepository;

    @Captor
    ArgumentCaptor<Account> accountCaptor;

    private final UUID tenantId = UUID.randomUUID();

    private AccountService service() {
        return new AccountService(accountRepository);
    }

    private Account account(String code, String name, AccountType type, String currency) {
        Account account = new Account(tenantId, code, name, type, currency);
        ReflectionTestUtils.setField(account, "id", UUID.randomUUID());
        return account;
    }

    private void bankExists(String currency) {
        when(accountRepository.findByTenantIdAndCode(tenantId, "1000"))
                .thenReturn(Optional.of(account("1000", "Bank", AccountType.ASSET, currency)));
    }

    private void saveReturnsTheSameAccount() {
        when(accountRepository.saveAndFlush(any(Account.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void list_returnsTheAccountsInTheOrderTheRepositoryGives() {
        when(accountRepository.findAllByTenantIdOrderByCode(tenantId)).thenReturn(List.of(
                account("1000", "Bank", AccountType.ASSET, "USD"),
                account("4000", "Sales Revenue", AccountType.REVENUE, "USD")));

        List<AccountResponse> response = service().list(tenantId);

        assertThat(response).hasSize(2);
        assertThat(response.get(0).code()).isEqualTo("1000");
        assertThat(response.get(0).type()).isEqualTo("ASSET");
        assertThat(response.get(1).name()).isEqualTo("Sales Revenue");
        assertThat(response.get(1).type()).isEqualTo("REVENUE");
        assertThat(response.get(1).currency()).isEqualTo("USD");
    }

    @Test
    void createExpense_usesTheBankCurrency_andTidiesTheName() {
        bankExists("EUR");
        saveReturnsTheSameAccount();

        AccountResponse response = service().create(tenantId, "5200", "  Operating Expenses ", "EXPENSE");

        verify(accountRepository).saveAndFlush(accountCaptor.capture());
        Account saved = accountCaptor.getValue();
        assertThat(saved.getCode()).isEqualTo("5200");
        assertThat(saved.getName()).isEqualTo("Operating Expenses");
        assertThat(saved.getAccountType()).isEqualTo(AccountType.EXPENSE);
        assertThat(saved.getCurrency()).isEqualTo("EUR");
        assertThat(response.code()).isEqualTo("5200");
        assertThat(response.type()).isEqualTo("EXPENSE");
        assertThat(response.currency()).isEqualTo("EUR");
    }

    @Test
    void createRevenue_isAllowed_andTheTypeIsNotCaseSensitive() {
        bankExists("USD");
        saveReturnsTheSameAccount();

        AccountResponse response = service().create(tenantId, "4100", "Services", "revenue");

        assertThat(response.type()).isEqualTo("REVENUE");
    }

    @Test
    void anAssetAccountCannotBeCreated() {
        assertThatThrownBy(() -> service().create(tenantId, "1500", "Petty cash", "ASSET"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("EXPENSE or REVENUE");

        verifyNoInteractions(accountRepository);
    }

    @Test
    void anUnknownType_isRefused() {
        assertThatThrownBy(() -> service().create(tenantId, "5400", "Whatever", "BANANA"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("EXPENSE or REVENUE");

        verifyNoInteractions(accountRepository);
    }

    @Test
    void aCodeThatAlreadyExists_isAConflict_andNothingIsSaved() {
        bankExists("USD");
        when(accountRepository.findByTenantIdAndCode(tenantId, "5200"))
                .thenReturn(Optional.of(account("5200", "Existing", AccountType.EXPENSE, "USD")));

        assertThatThrownBy(() -> service().create(tenantId, "5200", "Another", "EXPENSE"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("already exists");

        verify(accountRepository, org.mockito.Mockito.never()).saveAndFlush(any());
    }

    @Test
    void withoutABankAccount_theCurrencyIsUnknown_andItIsAConflict() {
        when(accountRepository.findByTenantIdAndCode(tenantId, "1000")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().create(tenantId, "5200", "Operating Expenses", "EXPENSE"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("no Bank account");
    }

    @Test
    void ifTwoPeopleCreateTheSameCodeAtTheSameTime_theLoserGetsAConflict() {
        bankExists("USD");
        when(accountRepository.saveAndFlush(any(Account.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThatThrownBy(() -> service().create(tenantId, "5200", "Operating Expenses", "EXPENSE"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("already exists");
    }
}