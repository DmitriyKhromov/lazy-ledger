package com.lazyledger.imports;

import com.lazyledger.accounts.AccountEntity;
import com.lazyledger.accounts.AccountRepository;
import com.lazyledger.accounts.AccountService;
import com.lazyledger.accounts.ChangeLogService;
import com.lazyledger.auth.UserRepository;
import com.lazyledger.common.ApiException;
import com.lazyledger.common.ApiFieldError;
import com.lazyledger.common.Fields;
import com.lazyledger.rules.RuleService;
import com.lazyledger.transactions.KeyCount;
import com.lazyledger.transactions.TransactionRepository;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional
public class ImportService {

    static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    private static final int FLUSH_BATCH = 500;

    public record ImportResponse(
            UUID id, UUID accountId, String accountName, String fileName, String importedByEmail, Instant createdAt,
            LocalDate periodFrom, LocalDate periodTo, int totalRows, int imported, int skippedDuplicates,
            int categorizedByRules, int unmatchedExisting) {
    }

    private record Key(LocalDate date, BigDecimal amount, String description) {
    }

    private final AccountService accountService;
    private final AccountRepository accounts;
    private final ImportRepository imports;
    private final TransactionRepository transactions;
    private final RuleService ruleService;
    private final ChangeLogService changeLog;
    private final UserRepository users;
    private final EntityManager em;
    private final JdbcTemplate jdbc;

    public ImportService(AccountService accountService, AccountRepository accounts, ImportRepository imports,
                         TransactionRepository transactions, RuleService ruleService, ChangeLogService changeLog,
                         UserRepository users, EntityManager em, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.accountService = accountService;
        this.accounts = accounts;
        this.imports = imports;
        this.transactions = transactions;
        this.ruleService = ruleService;
        this.changeLog = changeLog;
        this.users = users;
        this.em = em;
    }

    /** IMP-001..IMP-005, IMP-007. */
    public ImportResponse importFile(UUID userId, UUID accountId, MultipartFile file) {
        Fields f = new Fields();
        f.required("accountId", accountId);
        if (file == null) {
            f.add("file", "Файл обязателен");
        }
        f.check();
        if (file.getSize() > MAX_FILE_BYTES) {
            throw tooLarge();
        }
        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException e) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Не удалось прочитать файл");
        }

        AccountEntity account = accountService.findForUpdate(userId, accountId);

        CsvParser.Result parsed = CsvParser.parse(data);
        if (!parsed.valid()) {
            throw validationFailed(parsed);
        }
        List<CsvParser.Row> rows = parsed.rows();

        LocalDate from = rows.stream().map(CsvParser.Row::date).min(LocalDate::compareTo).orElseThrow();
        LocalDate to = rows.stream().map(CsvParser.Row::date).max(LocalDate::compareTo).orElseThrow();

        Map<Key, Integer> inFile = new HashMap<>();
        for (CsvParser.Row row : rows) {
            inFile.merge(new Key(row.date(), row.amount(), row.description()), 1, Integer::sum);
        }
        Map<Key, Long> inDb = new HashMap<>();
        for (KeyCount existing : transactions.countKeys(accountId, from, to)) {
            inDb.put(new Key(existing.bookedOn(), existing.amount(), existing.description()), existing.count());
        }
        Map<Key, Long> allowed = new HashMap<>();
        for (Map.Entry<Key, Integer> entry : inFile.entrySet()) {
            allowed.put(entry.getKey(), Math.max(0, entry.getValue() - inDb.getOrDefault(entry.getKey(), 0L)));
        }
        int unmatchedExisting = 0;
        for (Map.Entry<Key, Long> entry : inDb.entrySet()) {
            unmatchedExisting += (int) Math.max(0, entry.getValue() - inFile.getOrDefault(entry.getKey(), 0));
        }

        List<CsvParser.Row> toInsert = new ArrayList<>();
        for (CsvParser.Row row : rows) {
            Key key = new Key(row.date(), row.amount(), row.description());
            long left = allowed.get(key);
            if (left > 0) {
                allowed.put(key, left - 1);
                toInsert.add(row);
            }
        }

        ImportEntity record = imports.saveAndFlush(new ImportEntity(
                userId, accountId, fileName(file), from, to, rows.size(), toInsert.size(),
                rows.size() - toInsert.size(), unmatchedExisting));
        UUID importId = record.getId();
        Instant createdAt = record.getCreatedAt();
        String accountName = account.getName();

        em.clear();
        jdbc.batchUpdate("""
                insert into transactions (id, account_id, import_id, booked_on, amount, description)
                values (?, ?, ?, ?, ?, ?)""", toInsert, FLUSH_BATCH, (ps, row) -> {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, accountId);
            ps.setObject(3, importId);
            ps.setObject(4, row.date());
            ps.setBigDecimal(5, row.amount());
            ps.setString(6, row.description());
        });

        int categorized = ruleService.applyToImport(account, userId, importId);
        if (categorized > 0) {
            imports.updateCategorized(importId, categorized);
        }
        changeLog.record(account, userId, "IMPORT_COMPLETED", "Импортирован файл " + record.getFileName(), importId,
                toInsert.size());
        return new ImportResponse(importId, accountId, accountName, record.getFileName(), emailOf(userId), createdAt,
                from, to, rows.size(), toInsert.size(), rows.size() - toInsert.size(), categorized, unmatchedExisting);
    }

    /** IMP-006. */
    @Transactional(readOnly = true)
    public List<ImportResponse> list(UUID userId, UUID accountId) {
        List<ImportEntity> found = accountId == null
                ? imports.findAllAccessible(userId)
                : imports.findAllAccessibleByAccount(userId, accountId);
        Map<UUID, String> names = accountNames(userId);
        return found.stream().map(i -> toResponse(i, names.get(i.getAccountId()))).toList();
    }

    @Transactional(readOnly = true)
    public ImportResponse get(UUID userId, UUID id) {
        ImportEntity found = imports.findAccessible(id, userId).orElseThrow(ApiException::notFound);
        return toResponse(found, accountNames(userId).get(found.getAccountId()));
    }

    private Map<UUID, String> accountNames(UUID userId) {
        return accounts.findAccessible(userId).stream()
                .collect(Collectors.toMap(AccountEntity::getId, AccountEntity::getName));
    }

    private ImportResponse toResponse(ImportEntity i, String accountName) {
        return new ImportResponse(i.getId(), i.getAccountId(), accountName, i.getFileName(),
                emailOf(i.getCreatedByUserId()), i.getCreatedAt(),
                i.getPeriodFrom(), i.getPeriodTo(), i.getTotalRows(), i.getImported(), i.getSkippedDuplicates(),
                i.getCategorizedByRules(), i.getUnmatchedExisting());
    }

    private String emailOf(UUID userId) {
        if (userId == null) {
            return "";
        }
        return users.findById(userId).map(u -> u.getEmail()).orElse("");
    }

    private static String fileName(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank()) {
            return "import.csv";
        }
        name = name.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).trim();
        if (name.isEmpty()) {
            return "import.csv";
        }
        return name.length() > 255 ? name.substring(0, 255) : name;
    }

    private static ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "Файл больше 5 МБ", null);
    }

    private static ApiException validationFailed(CsvParser.Result parsed) {
        List<Map<String, Object>> importErrors = new ArrayList<>();
        for (CsvParser.Error error : parsed.errors()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("line", error.line());
            item.put("code", error.code());
            item.put("message", error.message());
            importErrors.add(item);
        }
        Map<String, Object> extras = new LinkedHashMap<>();
        extras.put("totalErrors", parsed.totalErrors());
        extras.put("importErrors", importErrors);
        return new ApiException(HttpStatus.BAD_REQUEST, "IMPORT_VALIDATION_FAILED",
                "Файл не прошёл проверку, ничего не импортировано", List.<ApiFieldError>of(), extras);
    }
}
