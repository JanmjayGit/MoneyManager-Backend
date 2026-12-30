package com.janmjay.expansetracker.service;

import com.janmjay.expansetracker.dto.ExpenseDTO;
import com.janmjay.expansetracker.entity.CategoryEntity;
import com.janmjay.expansetracker.entity.ExpenseEntity;
import com.janmjay.expansetracker.entity.ProfileEntity;
import com.janmjay.expansetracker.repository.CategoryRepository;
import com.janmjay.expansetracker.repository.ExpenseRepository;
import lombok.RequiredArgsConstructor;
import com.janmjay.expansetracker.sms.SmsReceipts;
import com.janmjay.expansetracker.sms.SmsCategories;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
@RequiredArgsConstructor
public class ExpenseService {

    private final CategoryRepository categoryRepository;
    private final ExpenseRepository expenseRepository;
    private final ProfileService profileService;
    private final SmsReceipts receipts;
    private final SmsCategories smsCategories;

    @Transactional
    public ExpenseDTO changeCategory(Long id, Long categoryId) {
        ProfileEntity profile = profileService.getCurrentProfile();
        var entry = expenseRepository.findById(id)
                .filter(e -> e.getProfile().getId() == profile.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (categoryId == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var category = categoryRepository.findByIdAndProfileId(categoryId, profile.getId())
                .filter(c -> "expense".equalsIgnoreCase(c.getType()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
        if (Objects.equals(entry.getIcon(), entry.getCategory().getIcon())) entry.setIcon(category.getIcon());
        entry.setCategory(category);
        smsCategories.remember(profile, entry.getName(), category);
        return toDTO(entry);
    }

    // Adds an Expense to the database
    @Transactional
    public ExpenseDTO addExpense(ExpenseDTO dto){
        ProfileEntity profile = profileService.getCurrentProfile();
        CategoryEntity category = categoryRepository.findByIdAndProfileId(dto.getCategoryId(), profile.getId())
                .filter(c -> "expense".equalsIgnoreCase(c.getType()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
        var review = dto.getSmsReviewId() == null ? null :
                receipts.findByIdAndOwnerIdAndEntryIdIsNull(dto.getSmsReviewId(), profile.getId())
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT));
        if (review != null && (dto.getAmount() == null || dto.getAmount().signum() <= 0 ||
                dto.getAmount().scale() > 2 || dto.getName() == null || dto.getName().isBlank() || dto.getDate() == null))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        ExpenseEntity newExpense = toEntity(dto,profile,category);
        newExpense = expenseRepository.save(newExpense);
        smsCategories.remember(profile, dto.getName(), category);
        if (review != null) review.resolve("expense", newExpense.getId());
        return toDTO(newExpense);
    }

    // Read all the expenses for current month or based on current and start date
    public List<ExpenseDTO> getCurrentMonthExpenseForCurrentUser(){
        ProfileEntity profile = profileService.getCurrentProfile();
        List<ExpenseEntity> list = expenseRepository.findByProfileIdOrderByDateDesc(profile.getId());
        return list.stream().map(this::toDTO).toList();
    }

    // delete expense by id for current users

    public void deleteExpense(Long expenseId){
        ProfileEntity profile = profileService.getCurrentProfile();
        ExpenseEntity entity = expenseRepository.findById(expenseId)
                .orElseThrow(() -> new RuntimeException("Expense not found or not accessible"));

        if(!Objects.equals(entity.getProfile().getId(), profile.getId())){
            throw new RuntimeException("Unauthorized access to delete expense");
        }
        expenseRepository.delete(entity);

    }

    // Get latest 5 expenses for current users
    public List<ExpenseDTO> getLatest5ExpensesForCurrentUser(){
        ProfileEntity profile = profileService.getCurrentProfile();
        List<ExpenseEntity> list = expenseRepository.findTop5ByProfileIdOrderByDateDesc(profile.getId());
        return list.stream().map(this::toDTO).toList();
    }

    // sum of total expenses for current users
    public BigDecimal getTotalExpenseForCurrentUser(){
        ProfileEntity profile = profileService.getCurrentProfile();
        BigDecimal total = expenseRepository.findTotalExpenseByProfileId(profile.getId());
        return total != null ? total : BigDecimal.ZERO;
    }

    // filter Expenses
    public List<ExpenseDTO> filterExpenses(LocalDate startDate, LocalDate endDate, String keyword, Sort sort){
        ProfileEntity profile = profileService.getCurrentProfile();
        List<ExpenseEntity> list = expenseRepository.findByProfileIdAndDateBetweenAndNameContainingIgnoreCase(profile.getId(), startDate,endDate,keyword,sort);
        return list.stream().map(this::toDTO).toList();
    }

    // Notifications
    public List<ExpenseDTO> getNotificationsForUserOnDate(Long profileId, LocalDate date){
        List<ExpenseEntity> list =  expenseRepository.findByProfileIdAndDate(profileId,date);
        return list.stream().map(this::toDTO).toList();
    }
    // helper methods
    private ExpenseEntity toEntity(ExpenseDTO dto, ProfileEntity profile, CategoryEntity categoty) {
        return ExpenseEntity.builder()
                .name(dto.getName())
                .icon(dto.getIcon())
                .amount(dto.getAmount())
                .date(dto.getDate())
                .profile(profile)
                .category(categoty)
                .build();

    }

    private ExpenseDTO toDTO(ExpenseEntity entity) {
        return ExpenseDTO.builder()
                .id(entity.getId())
                .name(entity.getName())
                .icon(entity.getIcon())
                .categoryId(entity.getCategory() != null ? entity.getCategory().getId(): null)
                .categoryName(entity.getCategory() != null ? entity.getCategory().getName() : "NA")
                .amount(entity.getAmount())
                .date(entity.getDate())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public byte[] exportExpensesToExcel() {
        // Fetch all expenses for the current user/month, or however you want to export
        List<ExpenseDTO> expenses = getCurrentMonthExpenseForCurrentUser();

        try (Workbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            Sheet sheet = workbook.createSheet("Expenses");

            // Header row
            Row headerRow = sheet.createRow(0);
            headerRow.createCell(0).setCellValue("Date");
            headerRow.createCell(1).setCellValue("Expense Name");
            headerRow.createCell(2).setCellValue("Category");
            headerRow.createCell(3).setCellValue("Amount");

            // Data rows
            int rowIdx = 1;
            for (ExpenseDTO expense : expenses) {
                Row row = sheet.createRow(rowIdx++);
                row.createCell(0).setCellValue(expense.getDate().toString()); // Adjust if not String
                row.createCell(1).setCellValue(expense.getName());
                row.createCell(2).setCellValue(expense.getCategoryName()); // Make sure this is available or fetch
                row.createCell(3).setCellValue(expense.getAmount().doubleValue());
            }

            workbook.write(out);
            return out.toByteArray();

        } catch (Exception e) {
            throw new RuntimeException("Failed to export expenses to Excel", e);
        }
    }
}
