package com.janmjay.expansetracker.service;

import com.janmjay.expansetracker.dto.IncomeDTO;
import com.janmjay.expansetracker.entity.CategoryEntity;
import com.janmjay.expansetracker.entity.IncomeEntity;
import com.janmjay.expansetracker.entity.ProfileEntity;
import com.janmjay.expansetracker.repository.CategoryRepository;
import com.janmjay.expansetracker.repository.IncomeRepository;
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
public class IncomeService {

    private final CategoryRepository categoryRepository;
    private final IncomeRepository incomeRepository;
    private final ProfileService profileService;
    private final SmsReceipts receipts;
    private final SmsCategories smsCategories;

    @Transactional
    public IncomeDTO changeCategory(Long id, Long categoryId) {
        ProfileEntity profile = profileService.getCurrentProfile();
        var entry = incomeRepository.findById(id)
                .filter(e -> e.getProfile().getId() == profile.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (categoryId == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var category = categoryRepository.findByIdAndProfileId(categoryId, profile.getId())
                .filter(c -> "income".equalsIgnoreCase(c.getType()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
        if (Objects.equals(entry.getIcon(), entry.getCategory().getIcon())) entry.setIcon(category.getIcon());
        entry.setCategory(category);
        smsCategories.remember(profile, entry.getName(), category);
        return toDTO(entry);
    }

    @Transactional
    public IncomeDTO addIncome(IncomeDTO dto){
        ProfileEntity profile = profileService.getCurrentProfile();
        CategoryEntity category = categoryRepository.findByIdAndProfileId(dto.getCategoryId(), profile.getId())
                .filter(c -> "income".equalsIgnoreCase(c.getType()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
        var review = dto.getSmsReviewId() == null ? null :
                receipts.findByIdAndOwnerIdAndEntryIdIsNull(dto.getSmsReviewId(), profile.getId())
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT));
        if (review != null && (dto.getAmount() == null || dto.getAmount().signum() <= 0 ||
                dto.getAmount().scale() > 2 || dto.getName() == null || dto.getName().isBlank() || dto.getDate() == null))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        IncomeEntity newExpense = toEntity(dto,profile,category);
        newExpense = incomeRepository.save(newExpense);
        smsCategories.remember(profile, dto.getName(), category);
        if (review != null) review.resolve("income", newExpense.getId());
        return toDTO(newExpense);
    }

    // delete expense by id for current users
    public void deleteIncome(Long incomeId){
        ProfileEntity profile = profileService.getCurrentProfile();
        IncomeEntity entity = incomeRepository.findById(incomeId)
                .orElseThrow(() -> new RuntimeException("income not found or not accessible"));

        if(!Objects.equals(entity.getProfile().getId(), profile.getId())){
            throw new RuntimeException("Unauthorized access to delete income");
        }
        incomeRepository.delete(entity);

    }
    // Read all the incomes for current month or based on current and start date
    public List<IncomeDTO> getCurrentMonthIncomeForCurrentUser(){
        ProfileEntity profile = profileService.getCurrentProfile();
        List<IncomeEntity> list = incomeRepository.findByProfileIdOrderByDateDesc(profile.getId());
        return list.stream().map(this::toDTO).toList();
    }

    // Get latest 5 incomes for current users
    public List<IncomeDTO> getLatest5IncomesForCurrentUser(){
        ProfileEntity profile = profileService.getCurrentProfile();
        List<IncomeEntity> list = incomeRepository.findTop5ByProfileIdOrderByDateDesc(profile.getId());
        return list.stream().map(this::toDTO).toList();
    }

    // sum of total incomes for current users
    public BigDecimal getTotalIncomesForCurrentUser(){
        ProfileEntity profile = profileService.getCurrentProfile();
        BigDecimal total = incomeRepository.findTotalIncomeByProfileId(profile.getId());
        return total != null ? total : BigDecimal.ZERO;
    }

    // filter incomes
    public List<IncomeDTO> filterIncomes(LocalDate startDate, LocalDate endDate, String keyword, Sort sort){
        ProfileEntity profile = profileService.getCurrentProfile();
        List<IncomeEntity> list = incomeRepository.findByProfileIdAndDateBetweenAndNameContainingIgnoreCase(profile.getId(), startDate,endDate,keyword,sort);
        return list.stream().map(this::toDTO).toList();
    }

    // helper methods
    private IncomeEntity toEntity(IncomeDTO dto, ProfileEntity profile, CategoryEntity category) {
        return IncomeEntity.builder()
                .name(dto.getName())
                .icon(dto.getIcon())
                .amount(dto.getAmount())
                .date(dto.getDate())
                .profile(profile)
                .category(category)
                .build();

    }

    private IncomeDTO toDTO(IncomeEntity entity) {
        return IncomeDTO.builder()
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

    public byte[] exportIncomesToExcel() {
        // Fetch all incomes for the current user/month, or however you want to export
        List<IncomeDTO> incomes = getCurrentMonthIncomeForCurrentUser();

        try (Workbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            Sheet sheet = workbook.createSheet("Incomes");

            // Header row
            Row headerRow = sheet.createRow(0);
            headerRow.createCell(0).setCellValue("Date");
            headerRow.createCell(1).setCellValue("Source");
            headerRow.createCell(2).setCellValue("Category");
            headerRow.createCell(3).setCellValue("Amount");

            // Data rows
            int rowIdx = 1;
            for (IncomeDTO income : incomes) {
                Row row = sheet.createRow(rowIdx++);
                row.createCell(0).setCellValue(income.getDate().toString()); // Adjust if not String
                row.createCell(1).setCellValue(income.getName());
                row.createCell(2).setCellValue(income.getCategoryName()); // Make sure this is available or fetch
                row.createCell(3).setCellValue(income.getAmount().doubleValue());
            }

            workbook.write(out);
            return out.toByteArray();

        } catch (Exception e) {
            throw new RuntimeException("Failed to export incomes to Excel", e);
        }
    }
}
