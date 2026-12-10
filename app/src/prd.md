Saya akan memposisikan **Vevyl sebagai aplikasi personal finance offline-first dengan AI sebagai financial assistant**, bukan sekadar aplikasi pencatatan pengeluaran yang ditambahkan chatbot.

Ada satu keputusan arsitektur yang saya tetapkan dalam PRD ini: menggunakan **Kotlin Native + Jetpack Compose**, dengan database lokal Room dan local LLM. Engine AI dibuat modular agar Anda tidak terkunci pada MediaPipe, LiteRT-LM, atau llama.cpp.

Berikut PRD yang bisa dijadikan dasar development menggunakan Android Studio, VS Code, maupun AI coding agent seperti Antigravity.

# PRODUCT REQUIREMENTS DOCUMENT (PRD)

# VEVYL — Offline AI Personal Finance

**Version:** 1.0\
**Status:** Initial Product Specification\
**Platform:** Android\
**Primary Language:** Kotlin\
**UI Framework:** Jetpack Compose\
**Database:** Room (SQLite)\
**AI Runtime:** On-device LLM (pluggable inference engine)\
**Architecture:** Offline-first, Local-first

---

# 1. Product Overview

## 1.1 Product Description

Vevyl adalah aplikasi pencatatan dan pengelolaan keuangan pribadi berbasis Android yang mengutamakan privasi, kemudahan penggunaan, dan kecerdasan buatan yang berjalan secara lokal di perangkat.

Vevyl memungkinkan pengguna mencatat pemasukan, pengeluaran, transfer antar-dompet, mengelola anggaran, menetapkan tujuan keuangan, serta mendapatkan analisis kondisi finansial menggunakan Large Language Model (LLM) tanpa harus mengirimkan data keuangan ke server eksternal.

Seluruh data keuangan disimpan secara lokal pada perangkat.

## 1.2 Product Vision

Menjadi personal finance assistant yang membantu pengguna memahami, mengontrol, dan memperbaiki kondisi keuangan melalui pencatatan terstruktur dan analisis AI yang privat.

## 1.3 Product Principles

1. **Offline-first:** Fitur utama tetap dapat digunakan tanpa internet.
2. **Privacy-first:** Data keuangan tidak dikirim ke server eksternal.
3. **AI-assisted:** AI membantu pengguna memahami kondisi keuangan, bukan mengambil keputusan finansial secara otomatis.
4. **Data-driven:** Semua insight AI harus berdasarkan data transaksi aktual.
5. **Simple UX:** Pencatatan transaksi harus cepat dan tidak rumit.
6. **Local ownership:** Pengguna memiliki kendali atas data dan ekspor datanya.

## 1.4 Target Users

- Mahasiswa yang ingin mengontrol uang bulanan.
- Karyawan yang ingin memantau pemasukan dan pengeluaran.
- Freelancer dengan pemasukan tidak tetap.
- Individu yang ingin membangun kebiasaan finansial sehat.
- Pengguna yang mengutamakan privasi data keuangan.

---

# 2. Product Scope

## 2.1 MVP Features

| Module          | Feature                | Priority |
| --------------- | ---------------------- | -------- |
| Dashboard       | Financial overview     | P0       |
| Transaction     | Income                 | P0       |
| Transaction     | Expense                | P0       |
| Transaction     | Transfer               | P0       |
| Wallet          | Multiple wallets       | P0       |
| Category        | Custom categories      | P0       |
| Reports         | Daily/monthly reports  | P0       |
| Budget          | Monthly budget         | P0       |
| AI Assistant    | Financial conversation | P0       |
| AI Assistant    | Financial insights     | P0       |
| AI Assistant    | Transaction analysis   | P0       |
| Settings        | Model management       | P0       |
| Settings        | Local backup/export    | P1       |
| Financial Goals | Savings targets        | P1       |
| Recurring       | Scheduled transactions | P1       |
| Security        | App lock               | P1       |

## 2.2 Out of Scope (MVP)

- Bank synchronization.
- Automatic bank transaction retrieval.
- Cloud synchronization.
- Multi-user accounts.
- Investment portfolio tracking.
- Cryptocurrency portfolio management.
- Financial institution integrations.
- Remote AI API.
- Automated financial transactions.

---

# 3. Functional Requirements

## 3.1 Dashboard

Dashboard merupakan halaman utama yang menampilkan kondisi finansial pengguna.

### Information displayed

- Total balance.
- Total income bulan berjalan.
- Total expenses bulan berjalan.
- Net cash flow.
- Recent transactions.
- Expense distribution.
- Monthly budget progress.
- AI financial insight.

### Business Rules

1. Total balance dihitung dari seluruh saldo wallet aktif.
2. Income dan expense dihitung berdasarkan tanggal transaksi.
3. Transfer internal tidak dihitung sebagai income atau expense.
4. Pengguna dapat mengganti periode laporan.
5. Dashboard diperbarui setelah perubahan transaksi.

## 3.2 Wallet Management

Pengguna dapat membuat beberapa dompet untuk merepresentasikan tempat penyimpanan uang.

Contoh:

- Cash.
- BCA.
- BRI.
- GoPay.
- DANA.
- OVO.

### Wallet Attributes

- ID.
- Name.
- Wallet type.
- Initial balance.
- Current balance.
- Currency.
- Icon.
- Color.
- Is active.
- Created at.
- Updated at.

### Business Rules

1. Pengguna dapat memiliki lebih dari satu wallet.
2. Wallet dapat diarsipkan.
3. Wallet yang memiliki transaksi tidak boleh dihapus secara langsung tanpa proses penanganan transaksi.
4. Saldo harus konsisten dengan riwayat transaksi.
5. Mata uang default adalah IDR.

## 3.3 Transaction Management

Modul transaksi adalah fungsi inti Vevyl.

### Transaction Types

- Income.
- Expense.
- Transfer.

### Transaction Attributes

- ID.
- Wallet ID.
- Category ID.
- Transaction type.
- Amount.
- Description.
- Transaction date.
- Created at.
- Updated at.

### Functional Requirements

Pengguna dapat:

- Menambahkan transaksi.
- Mengedit transaksi.
- Menghapus transaksi.
- Melihat detail transaksi.
- Memfilter transaksi berdasarkan tanggal.
- Memfilter transaksi berdasarkan kategori.
- Mencari transaksi berdasarkan deskripsi.
- Melihat riwayat transaksi.

### Business Rules

1. Amount harus lebih besar dari nol.
2. Setiap transaksi income dan expense harus memiliki wallet.
3. Income harus menggunakan kategori bertipe income.
4. Expense harus menggunakan kategori bertipe expense.
5. Transfer harus memiliki wallet asal dan wallet tujuan yang berbeda.
6. Transfer tidak boleh memengaruhi total income atau expense.
7. Penghapusan transaksi harus memperbarui saldo wallet.
8. Semua operasi perubahan saldo dan transaksi harus bersifat atomik.

## 3.4 Category Management

Kategori digunakan untuk mengelompokkan transaksi.

### Default Income Categories

- Salary.
- Business.
- Freelance.
- Investment Return.
- Gift.
- Other Income.

### Default Expense Categories

- Food & Beverage.
- Transportation.
- Shopping.
- Bills.
- Entertainment.
- Health.
- Education.
- Housing.
- Personal Care.
- Other Expense.

### Functional Requirements

- Membuat kategori.
- Mengedit kategori.
- Mengarsipkan kategori.
- Mengatur icon dan warna.
- Memfilter transaksi berdasarkan kategori.

Kategori bawaan tidak boleh dihapus secara permanen jika masih digunakan transaksi.

## 3.5 Budget Management

Pengguna dapat menentukan batas pengeluaran untuk kategori tertentu.

### Budget Attributes

- ID.
- Category ID.
- Period.
- Amount limit.
- Created at.
- Updated at.

### Business Rules

1. Budget memiliki periode bulanan.
2. Satu kategori dapat memiliki satu budget aktif per periode.
3. Progress budget dihitung dari total pengeluaran kategori pada periode tersebut.
4. Transfer tidak dihitung sebagai pengeluaran.
5. Pengguna mendapatkan indikator ketika penggunaan budget mencapai 50%, 80%, dan 100%.
6. Budget yang terlampaui ditampilkan sebagai over budget.

## 3.6 Financial Reports

Laporan digunakan untuk memahami kondisi finansial pengguna.

### Report Types

- Daily report.
- Weekly report.
- Monthly report.
- Yearly report.
- Category report.
- Wallet report.

### Report Metrics

- Total income.
- Total expense.
- Net cash flow.
- Average daily expense.
- Highest expense category.
- Lowest expense category.
- Spending trend.
- Budget utilization.

Semua laporan dihitung dari database lokal.

---

# 4. AI Financial Assistant

AI merupakan salah satu fitur pembeda utama Vevyl.

## 4.1 AI Architecture

AI menggunakan model bahasa lokal yang dijalankan langsung pada perangkat Android.

Arsitektur:

User Input\
↓\
AI Assistant\
↓\
Intent Understanding\
↓\
Financial Query / Tool Selection\
↓\
Room Database / Financial Repository\
↓\
Structured Financial Data\
↓\
LLM Reasoning\
↓\
Response to User

AI tidak mendapatkan akses langsung untuk menjalankan SQL bebas.

Aplikasi menyediakan fungsi finansial yang telah didefinisikan dan divalidasi.

## 4.2 Local LLM

Spesifikasi awal:

- Model family: Small Language Model.
- Parameter target: 1B–2B.
- Quantization: 4-bit.
- Model format: menyesuaikan inference engine.
- Inference: on-device.
- Internet: tidak diperlukan untuk inference.
- Language: Bahasa Indonesia dan English.

Model harus dievaluasi berdasarkan:

- RAM consumption.
- Model loading time.
- Token generation speed.
- Bahasa Indonesia.
- Instruction following.
- Structured output reliability.
- Device compatibility.

Model tidak boleh ditentukan secara permanen sebelum benchmark perangkat target.

## 4.3 AI Features

### A. Financial Chat

Pengguna dapat bertanya menggunakan bahasa natural.

Contoh:

- Berapa pengeluaran saya bulan ini?
- Kategori apa yang paling banyak menghabiskan uang?
- Apakah pengeluaran saya meningkat?
- Berapa sisa budget makan saya?
- Apakah kondisi keuangan saya sehat?
- Berapa rata-rata pengeluaran harian saya?

### B. Financial Insights

AI memberikan analisis berdasarkan data aktual.

Contoh:

"Pengeluaran transportasi bulan ini meningkat dibandingkan bulan sebelumnya. Sebagian besar kenaikan berasal dari transaksi transportasi pada minggu kedua."

Insight harus memiliki dasar data yang dapat ditelusuri.

### C. Spending Analysis

AI menganalisis:

- Pola pengeluaran.
- Perubahan pengeluaran.
- Kategori dominan.
- Pengeluaran tidak biasa.
- Tren cash flow.

### D. Budget Recommendations

AI dapat memberikan rekomendasi berdasarkan:

- Pendapatan.
- Pengeluaran.
- Budget yang telah ditentukan.
- Target tabungan.

Rekomendasi bersifat informatif dan tidak otomatis mengubah budget.

### E. Natural Language Transaction Input

Contoh input:

"Barusan beli makan siang 25 ribu pakai cash."

AI mengekstrak:

{\
"type": "expense",\
"amount": 25000,\
"category": "Food & Beverage",\
"wallet": "Cash",\
"description": "Makan siang"\
}

Aplikasi harus meminta konfirmasi pengguna sebelum menyimpan transaksi.

## 4.4 AI Without RAG

Vevyl tidak menggunakan arsitektur Retrieval-Augmented Generation (RAG) untuk MVP.

Sebagai gantinya, Vevyl menggunakan pendekatan **structured data retrieval + tool calling / function execution**.

Perbedaannya:

RAG:

- Mengambil dokumen relevan.
- Menyediakan konteks kepada LLM.
- Cocok untuk knowledge base dan dokumen.

Vevyl:

- Mengambil data keuangan melalui fungsi yang telah ditentukan.
- Menghitung agregasi secara deterministik.
- Mengirimkan hasil terstruktur kepada LLM.
- LLM menjelaskan hasil tersebut menggunakan bahasa natural.

Contoh tool yang disediakan:

- getFinancialSummary(period)
- getExpenseByCategory(period)
- getIncomeSummary(period)
- getBudgetStatus(period)
- getWalletBalances()
- compareFinancialPeriods(current, previous)
- getRecentTransactions(limit)

Perhitungan keuangan harus dilakukan oleh Kotlin/SQL, bukan diserahkan kepada LLM.

LLM bertugas memahami pertanyaan dan menjelaskan hasilnya.

## 4.5 AI Safety and Data Integrity

1. LLM tidak boleh mengarang nominal transaksi.
2. LLM tidak boleh mengarang saldo.
3. Semua angka finansial harus berasal dari hasil query.
4. LLM tidak boleh menghapus transaksi tanpa konfirmasi.
5. LLM tidak boleh mengubah data finansial tanpa persetujuan pengguna.
6. Jika data tidak tersedia, AI harus menyatakan bahwa data tidak cukup.
7. Prompt injection tidak boleh memberikan akses terhadap database atau fungsi di luar allowlist.
8. Data finansial tidak boleh dikirim ke layanan AI eksternal.

---

# 5. Database Design (ERD)

Database menggunakan Room dengan SQLite.

## 5.1 Core Tables

### wallets

- id: Long (PK)
- name: String
- type: String
- initial_balance: Long
- currency: String
- icon: String
- color: String
- is_active: Boolean
- created_at: Long
- updated_at: Long

### categories

- id: Long (PK)
- name: String
- type: String
- icon: String
- color: String
- is_default: Boolean
- is_active: Boolean
- created_at: Long

### transactions

- id: String (PK, UUID)
- wallet_id: Long (FK)
- category_id: Long? (FK)
- type: String
- amount: Long
- description: String?
- transaction_date: Long
- created_at: Long
- updated_at: Long

### transfers

- id: String (PK, UUID)
- source_wallet_id: Long (FK)
- destination_wallet_id: Long (FK)
- amount: Long
- description: String?
- transaction_date: Long
- created_at: Long

### budgets

- id: Long (PK)
- category_id: Long (FK)
- year: Int
- month: Int
- amount_limit: Long
- created_at: Long
- updated_at: Long

### financial_goals

- id: Long (PK)
- name: String
- target_amount: Long
- current_amount: Long
- deadline: Long?
- status: String
- created_at: Long
- updated_at: Long

### ai_conversations

- id: String (PK, UUID)
- title: String
- created_at: Long
- updated_at: Long

### ai_messages

- id: String (PK, UUID)
- conversation_id: String (FK)
- role: String
- content: String
- created_at: Long

### ai_insights

- id: String (PK, UUID)
- title: String
- description: String
- insight_type: String
- period_start: Long
- period_end: Long
- created_at: Long

### app_settings

- key: String (PK)
- value: String
- updated_at: Long

## 5.2 Relationships

- Wallet 1:N Transactions.
- Category 1:N Transactions.
- Category 1:N Budgets.
- Wallet 1:N Transfers sebagai source.
- Wallet 1:N Transfers sebagai destination.
- Conversation 1:N AI Messages.

Catatan: Financial goals dan AI insights merupakan modul tersendiri dan dapat dikembangkan setelah MVP.

---

# 6. Technical Architecture

## 6.1 Technology Stack

| Layer                | Technology                                            |
| -------------------- | ----------------------------------------------------- |
| Language             | Kotlin                                                |
| UI                   | Jetpack Compose                                       |
| Design               | Material 3                                            |
| Architecture         | MVVM                                                  |
| Database             | Room                                                  |
| Async                | Kotlin Coroutines                                     |
| Reactive State       | StateFlow                                             |
| Dependency Injection | Hilt atau manual DI                                   |
| Navigation           | Navigation Compose                                    |
| Preferences          | DataStore                                             |
| Charts               | Compose-compatible chart library                      |
| AI Runtime           | LiteRT-LM / llama.cpp Android / evaluated alternative |
| Serialization        | Kotlin Serialization                                  |
| Testing              | JUnit + Android Instrumented Tests                    |

## 6.2 Architecture Layers

Presentation Layer:

- Screens.
- Components.
- ViewModels.
- UI State.

Domain Layer:

- Use Cases.
- Business Rules.
- Domain Models.
- Repository Interfaces.

Data Layer:

- Room Database.
- DAO.
- Repository Implementations.
- Data Mappers.

AI Layer:

- LLM Engine Interface.
- Model Manager.
- Prompt Builder.
- Intent Parser.
- Financial Tool Registry.
- AI Response Processor.

## 6.3 AI Engine Abstraction

Buat interface agar inference engine dapat diganti tanpa mengubah business logic.

Contoh:

interface LocalLLMEngine {\
suspend fun loadModel(modelPath: String)\
suspend fun generate(prompt: String): String\
suspend fun unloadModel()\
fun isLoaded(): Boolean\
}

Implementasi dapat berupa:

- LiteRT-LM.
- llama.cpp Android.
- Engine lain yang kompatibel.

Jangan mengikat ViewModel secara langsung pada implementasi engine tertentu.

## 6.4 Application Flow

Transaction Flow:

Compose UI\
→ ViewModel\
→ AddTransactionUseCase\
→ TransactionRepository\
→ Room DAO\
→ SQLite

AI Flow:

Compose Chat\
→ AI ViewModel\
→ Intent Understanding\
→ Financial Tool Registry\
→ Financial Repository\
→ Structured Result\
→ Local LLM\
→ Response Processor\
→ Compose UI

---

# 7. User Interface Requirements

## 7.1 Main Navigation

Bottom navigation:

1. Home.
2. Transactions.
3. Budget.
4. AI Assistant.
5. Settings.

## 7.2 Main Screens

### Home

- Total balance.
- Income and expense summary.
- Cash flow chart.
- Recent transactions.
- Budget overview.
- AI insight card.

### Transactions

- Transaction history.
- Search and filters.
- Add transaction button.
- Transaction detail.

### Add Transaction

- Income / Expense / Transfer selector.
- Amount input.
- Wallet selection.
- Category selection.
- Date selection.
- Description.
- Save button.

### Budget

- Monthly budget overview.
- Category budget cards.
- Budget progress.
- Remaining budget.

### AI Assistant

- Chat interface.
- Suggested questions.
- Streaming response (jika didukung engine).
- Conversation history.
- AI loading indicator.
- Model availability status.

### Settings

- Currency.
- Theme.
- Model management.
- Model download/import.
- Storage information.
- Export data.
- App lock.
- About Vevyl.

---

# 8. Non-Functional Requirements

## 8.1 Performance

Target awal yang harus divalidasi pada perangkat nyata:

- App cold start: < 3 seconds (tanpa loading model).
- Database query sederhana: < 300 ms.
- Transaction save: < 500 ms.
- Dashboard load: < 1 second untuk dataset normal.
- Model loading: ditentukan berdasarkan benchmark perangkat.
- AI response: ditentukan berdasarkan model dan perangkat.

LLM tidak boleh memblokir main thread.

## 8.2 Privacy

- Semua transaksi disimpan secara lokal.
- Tidak ada telemetry yang memuat informasi finansial.
- Tidak ada pengiriman data finansial ke API AI eksternal.
- Model berjalan secara lokal.
- Ekspor data hanya dilakukan atas permintaan pengguna.

## 8.3 Reliability

- Database menggunakan transaksi atomik untuk perubahan finansial.
- Migration database harus diuji.
- Data tidak boleh hilang ketika aplikasi ditutup paksa.
- AI crash tidak boleh menyebabkan database rusak.
- Aplikasi tetap berfungsi ketika model belum diunduh.

## 8.4 Device Compatibility

Target awal:

- Android 10 atau lebih baru.
- ARM64-v8a.
- RAM minimum ditentukan melalui pengujian.
- Perangkat dengan dan tanpa akselerasi GPU harus dievaluasi.

Jangan mengasumsikan semua perangkat mendukung akselerasi LLM.

---

# 9. Security Requirements

1. Validasi seluruh input transaksi.
2. Gunakan UUID untuk identitas transaksi.
3. Gunakan parameterized queries.
4. Jangan memberikan akses SQL bebas kepada LLM.
5. Model hanya boleh mengakses fungsi yang diizinkan.
6. Sensitive settings dapat dilindungi menggunakan Android Keystore.
7. App lock menggunakan mekanisme autentikasi perangkat jika diaktifkan.
8. Backup harus memberikan informasi kepada pengguna bahwa file ekspor dapat berisi data sensitif.

---

# 10. Testing Strategy

## 10.1 Unit Testing

- Transaction calculation.
- Wallet balance calculation.
- Budget calculation.
- Monthly aggregation.
- Financial comparison.
- AI intent parsing.
- AI tool validation.

## 10.2 Integration Testing

- Room CRUD.
- Database migration.
- Transfer consistency.
- Transaction update and deletion.
- Repository integration.
- LLM engine initialization.
- LLM inference.
- AI tool execution.

## 10.3 AI Evaluation

Buat dataset pengujian minimal 50 pertanyaan finansial.

Contoh:

1. Berapa pengeluaran bulan ini?
2. Apa kategori pengeluaran terbesar?
3. Bandingkan pengeluaran bulan ini dengan bulan lalu.
4. Berapa sisa budget makan?
5. Apakah saya memiliki saldo yang cukup?
6. Tambahkan pengeluaran makan Rp25.000 menggunakan Cash.

Evaluasi:

- Intent accuracy.
- Tool selection accuracy.
- Numeric accuracy.
- Structured output validity.
- Hallucination rate.
- Indonesian language quality.

Target: semua angka finansial yang ditampilkan harus sesuai dengan hasil query database.

---

# 11. Development Roadmap

## Phase 1 — Foundation

- Setup Android project.
- Kotlin configuration.
- Jetpack Compose.
- Navigation.
- MVVM.
- Room.
- Dependency injection.
- Data models.

Deliverable: aplikasi dengan navigasi dan database lokal.

## Phase 2 — Core Finance

- Wallet management.
- Category management.
- Income.
- Expense.
- Transfer.
- Transaction history.
- Dashboard.

Deliverable: aplikasi pencatatan keuangan yang dapat digunakan tanpa AI.

## Phase 3 — Financial Management

- Monthly budget.
- Financial reports.
- Spending statistics.
- Financial goals.

Deliverable: pengelolaan keuangan dasar lengkap.

## Phase 4 — Local AI Foundation

- Benchmark model.
- Implementasi LocalLLMEngine.
- Model manager.
- Model loading.
- Inference.
- Model unloading.
- Prompt management.

Deliverable: model lokal berhasil menjawab prompt sederhana.

## Phase 5 — AI Financial Assistant

- Intent understanding.
- Financial tool registry.
- Structured data retrieval.
- Financial chat.
- AI insights.
- Natural language transaction input.
- Confirmation workflow.

Deliverable: AI mampu menganalisis data keuangan aktual.

## Phase 6 — Hardening

- Performance profiling.
- Memory optimization.
- Database migration tests.
- AI evaluation.
- Security review.
- Backup and restore.
- Release preparation.

Deliverable: MVP siap diuji oleh pengguna.

---

# 12. MVP Acceptance Criteria

Vevyl MVP dinyatakan berhasil apabila:

1. Pengguna dapat membuat dan mengelola wallet.
2. Pengguna dapat mencatat pemasukan dan pengeluaran.
3. Pengguna dapat melakukan transfer antar-wallet.
4. Saldo wallet selalu konsisten.
5. Pengguna dapat membuat kategori.
6. Pengguna dapat mengatur budget bulanan.
7. Dashboard menampilkan ringkasan finansial yang akurat.
8. Laporan dapat menampilkan data berdasarkan periode.
9. Aplikasi tetap berfungsi tanpa internet.
10. Model AI dapat dijalankan secara lokal.
11. AI dapat menjawab pertanyaan berdasarkan data aktual.
12. AI tidak mengarang angka finansial.
13. AI tidak mengubah transaksi tanpa persetujuan pengguna.
14. Kegagalan inference tidak memengaruhi integritas database.
15. Pengguna dapat mengekspor data keuangan.

---

# 13. Key Product Decisions

| Decision       | Initial Direction                             |
| -------------- | --------------------------------------------- |
| Platform       | Android                                       |
| Language       | Kotlin                                        |
| UI             | Jetpack Compose                               |
| Database       | Room                                          |
| Architecture   | MVVM + Repository                             |
| AI             | Local LLM                                     |
| Model Size     | 1B–2B target                                  |
| Quantization   | 4-bit target                                  |
| RAG            | Not used in MVP                               |
| AI Data Access | Structured retrieval + tools                  |
| Backend        | Not required                                  |
| Authentication | Not required                                  |
| Internet       | Optional, not required for core functionality |

---

# 14. Product Success Metrics

MVP evaluation:

- Transaction creation success rate.
- Financial calculation accuracy.
- Dashboard load time.
- Database reliability.
- Model loading success rate.
- AI intent accuracy.
- AI tool execution accuracy.
- AI hallucination rate.
- Offline feature availability.
- Memory consumption during inference.

---

# 15. Final Product Direction

Vevyl bukan chatbot yang kebetulan memiliki akses ke catatan pengeluaran.

Vevyl adalah aplikasi keuangan dengan financial intelligence yang dibangun di atas data terstruktur dan dapat dianalisis oleh AI lokal.

Prinsip utamanya:

**The database owns the facts. The AI explains the facts. The user owns the decisions.**

Database menjadi sumber kebenaran finansial. AI menjadi lapisan interpretasi dan analisis. Pengguna tetap menjadi pengambil keputusan.



## **Keputusan arsitektur yang perlu diperhatikan**

Ada tiga hal yang sengaja saya pisahkan agar development tidak terjebak pada masalah teknis yang sama seperti eksperimen Flutter sebelumnya.

**1. Jangan mulai dari AI**

Prioritas tertinggi

Selesaikan transaksi, wallet, kategori, dan laporan terlebih dahulu. Aplikasi harus tetap berguna meskipun model AI belum tersedia.

**2. Jangan mengunci inference engine**

Keputusan ditunda

Buat interface `LocalLLMEngine`. Benchmark LiteRT-LM dan llama.cpp Android pada perangkat fisik sebelum memilih implementasi final.

**3. Jangan menyerahkan perhitungan keuangan kepada LLM**

Wajib

SQL/Room menghitung angka. LLM memahami pertanyaan dan menjelaskan hasilnya. Ini penting agar AI tidak mengarang saldo atau pengeluaran.

## **ERD awal yang direkomendasikan**

[Designing a database schema for a budget tracker with Automigrate | Andrey Bogoyavlenskiy](https://images.openai.com/static-rsc-4/xTFjNnaO7mEsAhMmYPHRCIXeMdEBNvNhieiPXNiiZZTBg34cEPGt3fOg3lf4aBsm5rF55IpRWwPhrXQ7SDuI1HI3x9J0MiCf4jUTOWYuejTIaDkHjMNIoTb1I8GJUZ068pSv3UfMFl-e8imODk0meZu6AITakBtpdeOF50u9hrg?purpose=inline)

[bogoyavlensky.com](https://bogoyavlensky.com/blog/db-schema-for-budget-tracker-with-automigrate/?utm_source=chatgpt.com)

Untuk implementasi, saya menyarankan memulai dengan sembilan tabel inti pada PRD, tetapi implementasi awal cukup memakai `wallets`, `categories`, `transactions`, `transfers`, dan `budgets`. Tabel AI dan financial goals menyusul.

**Satu hal yang tidak boleh terlewat:** gunakan `Long` untuk nominal rupiah dalam satuan rupiah utuh, bukan `Double`. Hindari floating-point untuk perhitungan keuangan.

Langkah berikutnya yang paling tepat adalah memecah PRD ini menjadi **Technical Design Document (TDD), struktur package Kotlin, database schema Room, dan backlog task per sprint** agar bisa langsung dieksekusi di Android Studio atau Antigravity.