# Grovia Supermarket CRM

A Java and Spring Boot web app for day-to-day supermarket operations.

## Run it

Requirements: Java 21+ and Maven 3.6+.

```bash
mvn spring-boot:run
```

Open [http://localhost:8080](http://localhost:8080). The first run creates `./data/supermart.mv.db` and loads a 70-product sample catalog with generated product photography. H2 stores data on disk, so your entries remain after restarting the app. Product image assets are in `src/main/resources/static/images/products/`.

The customer storefront is the home page. Create a customer account with an Indian 10-digit mobile number to place cash-on-delivery orders, follow delivery status, submit post-delivery feedback, and ask the Grovia help assistant about an order. The store dashboard is available after manager sign-in.

Local demo manager:

- Email: `owner@grovia.example`
- Password: `GroviaDemo2026!`

The 70 packaged-product names, brands, barcodes, and package photos are matched from Open Food Facts. The photos are contributor images under CC BY-SA; per-product source URLs and attribution are in `src/main/resources/product-catalog.tsv` and `src/main/resources/static/images/products/SOURCES.txt`.

Store-specific prices, costs, inventory counts, customers, sales, expenses, suppliers, and deliveries are still local demo records. Customer phone numbers are synthetic and must not be called or texted; email addresses use reserved example domains. Import your store's POS and inventory records before using those figures operationally.

## Optional live integrations

- **Google Maps and GPS tracking:** Set `GOOGLE_MAPS_API_KEY` before running. Enable the Maps JavaScript API and restrict the key to your local/deployed website origin. Tracking can poll driver coordinates without a map key, but the interactive Google map needs one. The driver desk requests the delivery device's GPS permission.
- **AI order assistant:** Set `OPENAI_API_KEY` to enable intent-aware responses through the OpenAI Responses API. Without it, the assistant uses a small built-in order help fallback. Set `OPENAI_MODEL` to choose a supported model.
- **Manager account:** Override `GROVIA_ADMIN_EMAIL` and `GROVIA_ADMIN_PASSWORD` before first launch. Change the demo password before exposing the app to other users.

To build an executable jar:

```bash
mvn -DskipTests package
java -jar target/grovia-crm-1.0.0.jar
```

## Included workflows

- Overview dashboard with daily sales, transactions, profit after expenses, inventory valuation, low-stock alerts, and a 7-day sales view.
- Product catalog with SKU, category, unit, cost and selling price, opening stock, reorder thresholds, and manual stock adjustments.
- Checkout basket with multiple products, customer selection, discount, tax, payment method, receipt number, and stock validation.
- Sales ledger, customer directory, loyalty points, supplier contacts, and expense ledger.
- Reports for today, the last 7 days, and the current month, including top products, gross profit, payment mix, and daily sales.
- Stock movement records for checkouts and manual inventory adjustments.

This is a useful first release for a single store. Online payment processing, verified email/SMS, password reset, driver-specific accounts, returns/voids, supplier purchase orders and receiving, barcode scanner support, jurisdiction-specific tax configuration, database backups, and a production database such as PostgreSQL still need implementation before a live commercial rollout.
