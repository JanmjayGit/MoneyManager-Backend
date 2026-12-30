package com.janmjay.expansetracker;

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
    "spring.datasource.url=jdbc:h2:mem:categories;MODE=PostgreSQL","spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa","spring.datasource.password=","spring.jpa.hibernate.ddl-auto=create-drop",
    "SMS_PROFILE_ID=1","SMS_API_KEY=test-key",
    "JWT_SECRET_KEY=local-test-only-local-test-only-local-test-only","FRONTEND_URL=http://localhost",
    "BACKEND_URL=http://localhost","BREVO_EMAIL=test@example.invalid","BREVO_USERNAME=test","BREVO_PASSWORD=test"
})
@AutoConfigureMockMvc
class CategoryDeleteTest {
    @Autowired MockMvc mvc;
    @Autowired ProfileRepository profiles;
    @Autowired CategoryRepository categories;
    @Autowired IncomeRepository incomes;
    @Autowired ExpenseRepository expenses;
    @Autowired JwtUtil jwt;

    private static final String PATH = "/api/v1.0/categories/{id}";

    private ProfileEntity account(String name) {
        return profiles.save(ProfileEntity.builder().email(name + "@example.invalid")
                .password("test").isActive(true).build());
    }

    @Test void onlyOwnerCanDeleteUnusedCategory() throws Exception {
        var owner = account("owner");
        var other = account("other");
        long id = categories.save(CategoryEntity.builder().profile(owner).type("expense").name("Travel").build()).getId();
        String auth = "Bearer " + jwt.generateToken(owner.getEmail());
        mvc.perform(delete(PATH, id)).andExpect(status().is4xxClientError());
        mvc.perform(delete(PATH, id).header("Authorization", "Bearer " + jwt.generateToken(other.getEmail())))
                .andExpect(status().isNotFound());
        mvc.perform(delete(PATH, id).header("Authorization", auth)).andExpect(status().isNoContent());
        mvc.perform(delete(PATH, id).header("Authorization", auth)).andExpect(status().isNotFound());
    }

    @Test void linkedTransactionsBlockDeletion() throws Exception {
        var owner = account("linked");
        for (String type : new String[]{"expense", "income"}) {
            var category = categories.save(CategoryEntity.builder().profile(owner).type(type).name(type).build());
            if ("income".equals(type)) {
                incomes.save(IncomeEntity.builder().profile(owner).category(category).build());
            } else {
                expenses.save(ExpenseEntity.builder().profile(owner).category(category).build());
            }
            mvc.perform(delete(PATH, category.getId()).header("Authorization", "Bearer " + jwt.generateToken(owner.getEmail())))
                    .andExpect(status().isConflict());
            org.junit.jupiter.api.Assertions.assertTrue(categories.existsById(category.getId()));
        }
    }
}
