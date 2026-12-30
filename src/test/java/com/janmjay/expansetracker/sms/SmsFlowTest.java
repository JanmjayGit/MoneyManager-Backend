package com.janmjay.expansetracker.sms;

import com.janmjay.expansetracker.entity.*;
import com.janmjay.expansetracker.repository.*;
import com.janmjay.expansetracker.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:sms;MODE=PostgreSQL","spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa","spring.datasource.password=","spring.jpa.hibernate.ddl-auto=create-drop",
    "SMS_PROFILE_ID=1","SMS_EMPLOYER_NAME=North Works","SMS_API_KEY=test-key",
    "JWT_SECRET_KEY=local-test-only-local-test-only-local-test-only","FRONTEND_URL=http://localhost",
    "BACKEND_URL=http://localhost","BREVO_EMAIL=test@example.invalid","BREVO_USERNAME=test","BREVO_PASSWORD=test"
})
@AutoConfigureMockMvc
class SmsFlowTest {
    @Autowired MockMvc mvc;
    @Autowired ProfileRepository profiles;
    @Autowired CategoryRepository categories;
    @Autowired JwtUtil jwt;
    @Autowired ExpenseRepository expenses;


    @Autowired IncomeRepository incomes;

    @Test void importAndReview() throws Exception {
        var owner = profiles.save(ProfileEntity.builder().email("owner@example.invalid").password("test").isActive(true).build());
        for (String type : new String[]{"expense","income"})
            categories.save(CategoryEntity.builder().type(type).name(type).profile(owner).build());
        String token = "Bearer " + jwt.generateToken(owner.getEmail());
        String sms = "/api/transactions/sms";
        String debit = "INR 25 debited to Cafe on 30/12/26 Ref 123456";
        mvc.perform(post(sms).contentType("text/plain").content(debit)).andExpect(status().isUnauthorized());
        var request = post(sms).header("x-api-key","test-key").contentType("text/plain");
        mvc.perform(request.content(debit)).andExpect(status().isCreated());
        mvc.perform(request.content(debit)).andExpect(content().string("duplicate"));
        mvc.perform(request.content("Rs 100 credited from Mira on 30/12/26 Ref 345678")).andExpect(status().isCreated());
        mvc.perform(request.content("Rs 10 debited")).andExpect(status().isAccepted());
        var dashboard = get("/api/v1.0/dashboard").header("Authorization",token);
        mvc.perform(dashboard).andExpect(status().isOk()).andExpect(jsonPath("$.totalBalance").value(75))
            .andExpect(jsonPath("$.smsReviews[0].id").value(3));
        var review = post("/api/v1.0/expenses").header("Authorization",token).contentType("application/json").content("""
            {"smsReviewId":3,"categoryId":1,"name":"Taxi","date":"2026-12-30","amount":10}
            """);
        mvc.perform(review).andExpect(status().isCreated());
        mvc.perform(review).andExpect(status().isConflict());
        mvc.perform(dashboard).andExpect(jsonPath("$.totalBalance").value(65)).andExpect(jsonPath("$.smsReviews").isEmpty());

        mvc.perform(request.content("Rs 10 debited to Swiggy on 30/12/26")).andExpect(status().isCreated());
        mvc.perform(request.content("Rs 30 credited from North Works on 30/12/26")).andExpect(status().isCreated());
        var list = get("/api/v1.0/expenses").header("Authorization",token);
        mvc.perform(list).andExpect(jsonPath("$[*].categoryName",org.hamcrest.Matchers.hasItems("Food","Other Expense")));
        mvc.perform(get("/api/v1.0/incomes").header("Authorization",token))
            .andExpect(jsonPath("$[*].categoryName",org.hamcrest.Matchers.hasItems("Salary","Other Income")));
        var entry = expenses.findAll().stream().filter(e -> "Swiggy".equals(e.getName())).findFirst().orElseThrow();
        var edit = patch("/api/v1.0/expenses/"+entry.getId()+"/category")
            .header("Authorization",token).contentType("application/json");
        mvc.perform(edit.content("{\"categoryId\":2}")).andExpect(status().isBadRequest());
        var other = profiles.save(ProfileEntity.builder().email("different@example.invalid").password("test").isActive(true).build());
        var foreign = categories.save(CategoryEntity.builder().type("expense").name("Special").profile(other).build());
        mvc.perform(edit.content("{\"categoryId\":"+foreign.getId()+"}")).andExpect(status().isBadRequest());
        mvc.perform(edit.content("{\"categoryId\":1}")).andExpect(status().isOk());
        mvc.perform(request.content("Rs 11 debited to SWIGGY on 31/12/26 Ref 776655")).andExpect(status().isCreated());
        mvc.perform(request.content("Rs 11 credited from Swiggy on 31/12/26 Ref 776656")).andExpect(status().isCreated());
        mvc.perform(list).andExpect(jsonPath("$[0].categoryId").value(1));
        mvc.perform(get("/api/v1.0/incomes").header("Authorization",token))
            .andExpect(jsonPath("$[0].categoryName").value("Other Income"));
        incomes.save(IncomeEntity.builder().profile(owner).category(categories.findById(2L).orElseThrow())
            .name("Apollo").amount(java.math.BigDecimal.TEN).date(java.time.LocalDate.of(2026,1,1)).build());
        mvc.perform(request.content("Rs 500 credited from Apollo on 01/01/27 for salary Ref 991122")).andExpect(status().isCreated());
        var credits = get("/api/v1.0/incomes").header("Authorization",token);
        mvc.perform(credits).andExpect(jsonPath("$[0].categoryId").value(2));
        var latest = incomes.findByProfileIdOrderByDateDesc(owner.getId()).getFirst();
        long salary = categories.findByProfileId(owner.getId()).stream().filter(c -> c.getName().equals("Salary"))
            .findFirst().orElseThrow().getId();
        mvc.perform(patch("/api/v1.0/incomes/"+latest.getId()+"/category").header("Authorization",token)
            .contentType("application/json").content("{\"categoryId\":"+salary+"}")).andExpect(status().isOk());
        mvc.perform(request.content("Rs 500 credited from Apollo on 02/01/27 Ref 991123")).andExpect(status().isCreated());
        mvc.perform(credits).andExpect(jsonPath("$[0].categoryName").value("Salary"));
    }

    @Test void keywords() {
        for (String word : new String[]{"Petrol","fuel","HPCL","bpcl","Indian Oil"})
            org.junit.jupiter.api.Assertions.assertEquals("Petrol", SmsCategories.match("expense", word, ""));
        for (String word : new String[]{"Swiggy","Zomato","restaurant"})
            org.junit.jupiter.api.Assertions.assertEquals("Food", SmsCategories.match("expense", word, ""));
        for (String word : new String[]{"pharmacy","medical","hospital","clinic","Apollo"})
            org.junit.jupiter.api.Assertions.assertEquals("Medical", SmsCategories.match("expense", word, ""));
        org.junit.jupiter.api.Assertions.assertEquals("Bonus", SmsCategories.match("income","bonus from Employer","Employer"));
        org.junit.jupiter.api.Assertions.assertEquals("Salary", SmsCategories.match("income","salary",""));
        org.junit.jupiter.api.Assertions.assertEquals("Other Expense", SmsCategories.match("expense","salary",""));
    }
}
