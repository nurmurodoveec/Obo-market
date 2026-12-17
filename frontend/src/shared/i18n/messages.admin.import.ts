/**
 * Texts of the administrator's product import. `messages.ts` joins them with the rest, and the
 * same completeness test covers all four languages.
 */
export const adminImportUz = {
  'admin.import.open': 'Fayldan import',
  'admin.import.title': 'Mahsulotlarni import qilish',
  'admin.import.lead':
    'Ko‘p mahsulotni bitta fayl bilan qo‘shing yoki narxlarini yangilang. Fayl avval tekshiriladi, keyin siz saqlaysiz.',
  'admin.import.template.title': 'Andoza',
  'admin.import.template.hint':
    'Andozani jadval dasturida to‘ldiring. Ustun nomlari o‘zgarmasin; har qator bitta mahsulot.',
  'admin.import.template.download': 'Andozani yuklab olish (CSV)',
  'admin.import.file.title': 'Fayl',
  'admin.import.file.hint':
    'CSV (UTF-8) yoki XLSX, 5 MB gacha, 2000 qatorgacha. Bo‘sh katak saqlangan qiymatni o‘zgartirmaydi. Fayl tavsif va rasmlarni o‘zgartirmaydi, mahsulotni arxivlamaydi.',
  'admin.import.file.choose': 'Fayl tanlash',
  'admin.import.file.other': 'Boshqa fayl tanlash',
  'admin.import.file.checking': 'Tekshirilmoqda…',
  'admin.import.file.problem.type': 'Faqat .csv yoki .xlsx fayl tanlang.',
  'admin.import.file.problem.size': 'Fayl bo‘sh yoki 5 MB dan katta.',
  'admin.import.file.problem.unreadable': 'Faylni o‘qib bo‘lmadi. Qayta tanlang.',
  'admin.import.review.title': 'Ko‘rik',
  'admin.import.review.file': 'Fayl: {name}',
  'admin.import.review.created': 'Yangi mahsulotlar',
  'admin.import.review.updated': 'O‘zgaradigan mahsulotlar',
  'admin.import.review.errors': 'Xato qatorlar',
  'admin.import.review.refused':
    'Xato qatorlar bor, shuning uchun hech narsa saqlanmaydi. Faylni tuzatib, qayta tanlang.',
  'admin.import.review.ready':
    'Hamma qator to‘g‘ri. Hali hech narsa saqlanmadi. Ko‘rik {time} gacha amal qiladi.',
  'admin.import.review.toFix': 'Tuzatish kerak',
  'admin.import.review.rows': 'Nima saqlanadi',
  'admin.import.row': '{row}-qator',
  'admin.import.row.whole': 'butun qator',
  'admin.import.action.CREATE': 'Yangi',
  'admin.import.action.UPDATE': 'O‘zgaradi',
  'admin.import.problem.COLUMN_COUNT': 'ustunlar soni andozadagidan boshqa',
  'admin.import.problem.FORMULA': 'formulaga o‘xshash qiymat (=, + yoki @ bilan boshlanadi)',
  'admin.import.problem.PACKAGING': 'qadoq sonlari bir-biriga to‘g‘ri kelmaydi',
  'admin.import.problem.INVALID_VALUE': 'qiymat noto‘g‘ri yoki bo‘sh',
  'admin.import.problem.DUPLICATE_SKU': 'bu SKU faylda takrorlangan',
  'admin.import.problem.CATEGORY_NOT_FOUND': 'bunday kategoriya yo‘q',
  'admin.import.problem.UZ_NAME_REQUIRED': 'yangi mahsulotga o‘zbekcha (lotin) nom kerak',
  'admin.import.problem.unknown': 'qiymat qabul qilinmadi',
  'admin.import.more': 'Yana {count} ta qatorni ko‘rsatish',
  'admin.import.apply': '{count} ta mahsulotni saqlash',
  'admin.import.recheck': 'Faylni qayta tekshirish',
  'admin.import.done': 'Import qilindi. Yangi: {created}, o‘zgardi: {updated}.',
  'admin.import.again': 'Yana fayl import qilish',
  'admin.import.error.INVALID_IMPORT_FILE':
    'Faylni import qilib bo‘lmaydi. Ustunlar andozadagidek bo‘lsin; formula, sana yoki kasr son bo‘lmasin; mahsulot qatorlari 1 tadan 2000 tagacha bo‘lsin.',
  'admin.import.error.INVALID_UPLOAD': 'Fayl buzilgan yoki juda katta.',
  'admin.import.error.IMPORT_BUSY':
    'Hozir boshqa fayllar tekshirilmoqda. Birozdan keyin qayta urinib ko‘ring.',
  'admin.import.error.IMPORT_EXPIRED': 'Ko‘rik muddati o‘tdi. Faylni qayta tekshiring.',
  'admin.import.error.IMPORT_CONFLICT':
    'Ko‘rikdan keyin mahsulotlar o‘zgargan. Hech narsa saqlanmadi; faylni qayta tekshiring.',
  'admin.import.error.IMPORT_GONE': 'Bu ko‘rik endi yaroqsiz. Faylni qayta tekshiring.',
} as const

type AdminImportMessages = Record<keyof typeof adminImportUz, string>

export const adminImportUzc: AdminImportMessages = {
  'admin.import.open': 'Файлдан импорт',
  'admin.import.title': 'Маҳсулотларни импорт қилиш',
  'admin.import.lead':
    'Кўп маҳсулотни битта файл билан қўшинг ёки нархларини янгиланг. Файл аввал текширилади, кейин сиз сақлайсиз.',
  'admin.import.template.title': 'Андоза',
  'admin.import.template.hint':
    'Андозани жадвал дастурида тўлдиринг. Устун номлари ўзгармасин; ҳар қатор битта маҳсулот.',
  'admin.import.template.download': 'Андозани юклаб олиш (CSV)',
  'admin.import.file.title': 'Файл',
  'admin.import.file.hint':
    'CSV (UTF-8) ёки XLSX, 5 МБ гача, 2000 қаторгача. Бўш катак сақланган қийматни ўзгартирмайди. Файл тавсиф ва расмларни ўзгартирмайди, маҳсулотни архивламайди.',
  'admin.import.file.choose': 'Файл танлаш',
  'admin.import.file.other': 'Бошқа файл танлаш',
  'admin.import.file.checking': 'Текширилмоқда…',
  'admin.import.file.problem.type': 'Фақат .csv ёки .xlsx файл танланг.',
  'admin.import.file.problem.size': 'Файл бўш ёки 5 МБ дан катта.',
  'admin.import.file.problem.unreadable': 'Файлни ўқиб бўлмади. Қайта танланг.',
  'admin.import.review.title': 'Кўрик',
  'admin.import.review.file': 'Файл: {name}',
  'admin.import.review.created': 'Янги маҳсулотлар',
  'admin.import.review.updated': 'Ўзгарадиган маҳсулотлар',
  'admin.import.review.errors': 'Хато қаторлар',
  'admin.import.review.refused':
    'Хато қаторлар бор, шунинг учун ҳеч нарса сақланмайди. Файлни тузатиб, қайта танланг.',
  'admin.import.review.ready':
    'Ҳамма қатор тўғри. Ҳали ҳеч нарса сақланмади. Кўрик {time} гача амал қилади.',
  'admin.import.review.toFix': 'Тузатиш керак',
  'admin.import.review.rows': 'Нима сақланади',
  'admin.import.row': '{row}-қатор',
  'admin.import.row.whole': 'бутун қатор',
  'admin.import.action.CREATE': 'Янги',
  'admin.import.action.UPDATE': 'Ўзгаради',
  'admin.import.problem.COLUMN_COUNT': 'устунлар сони андозадагидан бошқа',
  'admin.import.problem.FORMULA': 'формулага ўхшаш қиймат (=, + ёки @ билан бошланади)',
  'admin.import.problem.PACKAGING': 'қадоқ сонлари бир-бирига тўғри келмайди',
  'admin.import.problem.INVALID_VALUE': 'қиймат нотўғри ёки бўш',
  'admin.import.problem.DUPLICATE_SKU': 'бу SKU файлда такрорланган',
  'admin.import.problem.CATEGORY_NOT_FOUND': 'бундай категория йўқ',
  'admin.import.problem.UZ_NAME_REQUIRED': 'янги маҳсулотга ўзбекча (лотин) ном керак',
  'admin.import.problem.unknown': 'қиймат қабул қилинмади',
  'admin.import.more': 'Яна {count} та қаторни кўрсатиш',
  'admin.import.apply': '{count} та маҳсулотни сақлаш',
  'admin.import.recheck': 'Файлни қайта текшириш',
  'admin.import.done': 'Импорт қилинди. Янги: {created}, ўзгарди: {updated}.',
  'admin.import.again': 'Яна файл импорт қилиш',
  'admin.import.error.INVALID_IMPORT_FILE':
    'Файлни импорт қилиб бўлмайди. Устунлар андозадагидек бўлсин; формула, сана ёки каср сон бўлмасин; маҳсулот қаторлари 1 тадан 2000 тагача бўлсин.',
  'admin.import.error.INVALID_UPLOAD': 'Файл бузилган ёки жуда катта.',
  'admin.import.error.IMPORT_BUSY':
    'Ҳозир бошқа файллар текширилмоқда. Бироздан кейин қайта уриниб кўринг.',
  'admin.import.error.IMPORT_EXPIRED': 'Кўрик муддати ўтди. Файлни қайта текширинг.',
  'admin.import.error.IMPORT_CONFLICT':
    'Кўрикдан кейин маҳсулотлар ўзгарган. Ҳеч нарса сақланмади; файлни қайта текширинг.',
  'admin.import.error.IMPORT_GONE': 'Бу кўрик энди яроқсиз. Файлни қайта текширинг.',
}

export const adminImportRu: AdminImportMessages = {
  'admin.import.open': 'Импорт из файла',
  'admin.import.title': 'Импорт товаров',
  'admin.import.lead':
    'Добавьте много товаров одним файлом или обновите их цены. Сначала файл проверяется, потом вы сохраняете.',
  'admin.import.template.title': 'Шаблон',
  'admin.import.template.hint':
    'Заполните шаблон в табличной программе. Названия столбцов не меняйте; одна строка — один товар.',
  'admin.import.template.download': 'Скачать шаблон (CSV)',
  'admin.import.file.title': 'Файл',
  'admin.import.file.hint':
    'CSV (UTF-8) или XLSX, до 5 МБ, до 2000 строк. Пустая ячейка не меняет сохранённое значение. Файл не меняет описания и фото и не отправляет товар в архив.',
  'admin.import.file.choose': 'Выбрать файл',
  'admin.import.file.other': 'Выбрать другой файл',
  'admin.import.file.checking': 'Проверяется…',
  'admin.import.file.problem.type': 'Выберите файл .csv или .xlsx.',
  'admin.import.file.problem.size': 'Файл пуст или больше 5 МБ.',
  'admin.import.file.problem.unreadable': 'Не удалось прочитать файл. Выберите его снова.',
  'admin.import.review.title': 'Проверка',
  'admin.import.review.file': 'Файл: {name}',
  'admin.import.review.created': 'Новые товары',
  'admin.import.review.updated': 'Товары, которые изменятся',
  'admin.import.review.errors': 'Строки с ошибками',
  'admin.import.review.refused':
    'Есть строки с ошибками, поэтому ничего не будет сохранено. Исправьте файл и выберите его снова.',
  'admin.import.review.ready':
    'Все строки верны. Пока ничего не сохранено. Проверка действует до {time}.',
  'admin.import.review.toFix': 'Нужно исправить',
  'admin.import.review.rows': 'Что будет сохранено',
  'admin.import.row': 'Строка {row}',
  'admin.import.row.whole': 'вся строка',
  'admin.import.action.CREATE': 'Новый',
  'admin.import.action.UPDATE': 'Изменится',
  'admin.import.problem.COLUMN_COUNT': 'столбцов не столько, сколько в шаблоне',
  'admin.import.problem.FORMULA': 'значение похоже на формулу (начинается с =, + или @)',
  'admin.import.problem.PACKAGING': 'количества в упаковке не сходятся',
  'admin.import.problem.INVALID_VALUE': 'значение неверно или пусто',
  'admin.import.problem.DUPLICATE_SKU': 'этот SKU повторяется в файле',
  'admin.import.problem.CATEGORY_NOT_FOUND': 'такой категории нет',
  'admin.import.problem.UZ_NAME_REQUIRED': 'новому товару нужно узбекское название (латиницей)',
  'admin.import.problem.unknown': 'значение не принято',
  'admin.import.more': 'Показать ещё {count}',
  'admin.import.apply': 'Сохранить товары: {count}',
  'admin.import.recheck': 'Проверить файл снова',
  'admin.import.done': 'Импорт выполнен. Новых: {created}, изменено: {updated}.',
  'admin.import.again': 'Импортировать ещё файл',
  'admin.import.error.INVALID_IMPORT_FILE':
    'Файл нельзя импортировать. Столбцы должны быть как в шаблоне; без формул, дат и дробных чисел; строк с товарами от 1 до 2000.',
  'admin.import.error.INVALID_UPLOAD': 'Файл повреждён или слишком большой.',
  'admin.import.error.IMPORT_BUSY':
    'Сейчас проверяются другие файлы. Попробуйте ещё раз чуть позже.',
  'admin.import.error.IMPORT_EXPIRED': 'Срок проверки истёк. Проверьте файл снова.',
  'admin.import.error.IMPORT_CONFLICT':
    'После проверки товары изменились. Ничего не сохранено; проверьте файл снова.',
  'admin.import.error.IMPORT_GONE': 'Эта проверка больше не действует. Проверьте файл снова.',
}

export const adminImportEn: AdminImportMessages = {
  'admin.import.open': 'Import from a file',
  'admin.import.title': 'Import products',
  'admin.import.lead':
    'Add many products with one file, or update their prices. The file is checked first; then you save.',
  'admin.import.template.title': 'Template',
  'admin.import.template.hint':
    'Fill in the template in a spreadsheet program. Keep the column names; one row is one product.',
  'admin.import.template.download': 'Download the template (CSV)',
  'admin.import.file.title': 'File',
  'admin.import.file.hint':
    'CSV (UTF-8) or XLSX, up to 5 MB and 2000 rows. An empty cell leaves the stored value as it is. A file cannot change descriptions or pictures, and cannot archive a product.',
  'admin.import.file.choose': 'Choose a file',
  'admin.import.file.other': 'Choose another file',
  'admin.import.file.checking': 'Checking…',
  'admin.import.file.problem.type': 'Choose a .csv or .xlsx file.',
  'admin.import.file.problem.size': 'The file is empty or larger than 5 MB.',
  'admin.import.file.problem.unreadable': 'The file could not be read. Choose it again.',
  'admin.import.review.title': 'Review',
  'admin.import.review.file': 'File: {name}',
  'admin.import.review.created': 'New products',
  'admin.import.review.updated': 'Products that will change',
  'admin.import.review.errors': 'Rows with errors',
  'admin.import.review.refused':
    'Some rows have errors, so nothing will be saved. Correct the file and choose it again.',
  'admin.import.review.ready':
    'Every row is good. Nothing has been saved yet. This review is good until {time}.',
  'admin.import.review.toFix': 'To correct',
  'admin.import.review.rows': 'What will be saved',
  'admin.import.row': 'Row {row}',
  'admin.import.row.whole': 'the whole row',
  'admin.import.action.CREATE': 'New',
  'admin.import.action.UPDATE': 'Will change',
  'admin.import.problem.COLUMN_COUNT': 'not as many columns as the template has',
  'admin.import.problem.FORMULA': 'the value looks like a formula (starts with =, + or @)',
  'admin.import.problem.PACKAGING': 'the package quantities do not add up',
  'admin.import.problem.INVALID_VALUE': 'the value is wrong or missing',
  'admin.import.problem.DUPLICATE_SKU': 'this SKU is repeated in the file',
  'admin.import.problem.CATEGORY_NOT_FOUND': 'there is no such category',
  'admin.import.problem.UZ_NAME_REQUIRED': 'a new product needs an Uzbek (Latin) name',
  'admin.import.problem.unknown': 'the value was not accepted',
  'admin.import.more': 'Show {count} more rows',
  'admin.import.apply': 'Save {count} products',
  'admin.import.recheck': 'Check the file again',
  'admin.import.done': 'Imported. New: {created}, changed: {updated}.',
  'admin.import.again': 'Import another file',
  'admin.import.error.INVALID_IMPORT_FILE':
    'This file cannot be imported. Keep the template’s columns; no formulas, dates or fractions; between 1 and 2000 product rows.',
  'admin.import.error.INVALID_UPLOAD': 'The file is damaged or too large.',
  'admin.import.error.IMPORT_BUSY': 'Other files are being checked right now. Try again shortly.',
  'admin.import.error.IMPORT_EXPIRED': 'The review has expired. Check the file again.',
  'admin.import.error.IMPORT_CONFLICT':
    'Products changed after the review. Nothing was saved; check the file again.',
  'admin.import.error.IMPORT_GONE': 'This review is no longer good. Check the file again.',
}
