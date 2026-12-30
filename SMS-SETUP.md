# Connect Android bank alerts

## Prepare your account

Set SMS_PROFILE_ID to your active account ID from the signed-in profile response or tbl_profiles.id. Check the ID separately in each database. Optionally set SMS_EMPLOYER_NAME to the employer name as it appears in your credits. Restart Spring after changing settings. Category IDs are no longer needed.

## Automatic categories

The backend uses the saved choice for this profile, transaction type and payee first. It also checks the latest matching older manual entry. It then checks the SMS for keywords.

- Credits with bonus go to Bonus, even when the employer is mentioned. Salary or the configured employer goes to Salary. Other credits go to Other Income.
- Debits with petrol, fuel, HPCL, BPCL or Indian Oil go to Petrol. Swiggy, Zomato or restaurant go to Food. Pharmacy, medical, hospital, clinic or Apollo go to Medical. Other debits go to Other Expense.

Each category is created on first use for this profile and type. To override a category, open Income or Expense, click the category under the entry name and save your choice. This changes the selected entry and future SMS with the same payee and type. Earlier entries stay as they were. A manual entry or a completed review also records your choice. Without a payee, the entry shows Bank debit or Bank credit and edits apply only to that entry.

## Deploy

1. Run `openssl rand -hex 32` locally. Keep the output private. Set SMS_API_KEY to that value in the backend host's secret settings. Set the profile ID above. Never put the key in Vite, source control or a shared macro.
2. Deploy the MoneyManager Backend folder using its Dockerfile, including .mvn. Preserve POSTGRE_URL (JDBC), POSTGRE_USERNAME, POSTGRE_PASSWORD, JWT_SECRET_KEY, BREVO_USERNAME, BREVO_PASSWORD, BREVO_EMAIL and FRONTEND_URL. Use a persistent PostgreSQL database. Back up before deployment. Hibernate update creates sms_receipts and sms_category_preferences. Set SERVER_PORT to the port your host routes to the container, for example 9090.
3. Replace local database and URL settings with the production environment bindings before building. Assign a public HTTPS domain and set BACKEND_URL to that origin without a trailing slash. Remove any host override of SERVER_SERVLET_CONTEXT_PATH. Verify GET /api/v1.0/health returns Application is running. Keep both /api/v1.0 and /api/transactions/sms routed to Spring.
4. Set VITE_API_URL in the frontend host to https://YOUR-BACKEND-DOMAIN/api/v1.0 and rebuild with npm run build. Publish dist with the existing SPA routing. Deploy both updates before using review.

## Finish the existing macro

1. Keep the two SMS triggers for debited or credited. Limit them to your bank sender IDs. Exclude OTP and verification messages on the phone before forwarding. The server filter runs after transmission. Sender text alone does not prove a transfer.
2. Edit HTTP Request. In Settings choose POST and the direct HTTPS URL https://YOUR-BACKEND-DOMAIN/api/transactions/sms without /v1.0. Leave Allow any certificate and Basic Authorization off. Turn off Follow redirects.
3. In Header Params add x-api-key and the generated value, without quotes or Bearer. Leave Query Params empty.
4. In Content Body select text/plain and insert SMS Message via the magic text picker. Send just the original message. Save the action and macro, enable it, grant SMS permission and set Android battery use to Unrestricted.
5. Use a test account if possible. Temporarily allow your own test sender, then send the phone this synthetic message from that sender.

    INR 1.00 debited to Test Cafe on 30/12/2026 Ref 987654321001

6. Refresh December 2026 in the dashboard, or substitute today's date and select that month. Repeat the same SMS and check the total stays unchanged. Delete the test expense from Expense and restore the bank-only sender list. A deleted test's reference stays reserved. Use a different reference for another test.

## Interpret the HTTP result

- 201 saved. Refresh the month in the SMS.
- 202 needs review. Check the message and edit type, category, amount, payee and date before saving. Review is only needed if the transaction direction, date or amount is unclear.
- 200 duplicate or ignored. Duplicates use the bank reference per profile, falling back to normalized message text if absent.
- 401 missing or wrong key. 503 missing or inactive profile. 415 wrong content type.

The parser targets INR, Rs and ₹ amounts and day-first dates. Review raw text is stored in PostgreSQL until resolved. Configure the host to omit request bodies and secret headers from logs. Review imported entries against your statement, especially after a bank changes its SMS format.
