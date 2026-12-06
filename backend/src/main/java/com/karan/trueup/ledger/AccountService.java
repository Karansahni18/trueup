package com.karan.trueup.ledger;

import com.karan.trueup.common.exception.BadRequestException;
import com.karan.trueup.common.exception.ConflictException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class AccountService {

    private static final String BANK_ACCOUNT_CODE = "1000";
    private static final Set<AccountType> CREATABLE_TYPES = EnumSet.of(AccountType.EXPENSE, AccountType.REVENUE);
    private static final String TYPE_MESSAGE = "Account type must be EXPENSE or REVENUE.";

    private final AccountRepository accountRepository;

    public AccountService(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> list(UUID tenantId) {
        return accountRepository.findAllByTenantIdOrderByCode(tenantId).stream()
                .map(AccountService::toResponse)
                .toList();
    }

    @Transactional
    public AccountResponse create(UUID tenantId, String code, String name, String type) {
        AccountType accountType = parseType(type);

        Account bank = accountRepository.findByTenantIdAndCode(tenantId, BANK_ACCOUNT_CODE)
                .orElseThrow(() -> new ConflictException(
                        "This business has no Bank account, so its currency is unknown."));
        if (accountRepository.findByTenantIdAndCode(tenantId, code).isPresent()) {
            throw new ConflictException("An account with code " + code + " already exists.");
        }

        Account account = new Account(tenantId, code, name.trim(), accountType, bank.getCurrency());
        try {
            accountRepository.saveAndFlush(account);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("An account with code " + code + " already exists.");
        }
        return toResponse(account);
    }

    private static AccountType parseType(String type) {
        try {
            AccountType parsed = AccountType.valueOf(type.trim().toUpperCase(Locale.ROOT));
            if (CREATABLE_TYPES.contains(parsed)) {
                return parsed;
            }
        } catch (IllegalArgumentException ignored) {
            // falls through to the error below
        }
        throw new BadRequestException(TYPE_MESSAGE);
    }

    private static AccountResponse toResponse(Account account) {
        return new AccountResponse(account.getId(), account.getCode(), account.getName(),
                account.getAccountType().name(), account.getCurrency());
    }
}