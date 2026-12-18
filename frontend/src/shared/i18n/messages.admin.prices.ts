/**
 * Texts of the prices the administrator agrees with single customers. `messages.ts` joins them
 * with the rest, and the same completeness test covers all four languages.
 */
export const adminPricesUz = {
  'admin.prices.open': 'Shaxsiy narxlar',
  'admin.prices.title': 'Shaxsiy narxlar',
  'admin.prices.lead':
    'Kelishilgan narx bo‘lsa, mijoz shu qadoq uchun ro‘yxatdagi narxni emas, o‘sha narxni to‘laydi. Bu narxlar mijozga ulgurji narx berilgandan keyin amal qiladi.',
  'admin.prices.notWholesale':
    'Bu mijozga hali ulgurji narx berilmagan: kelishilgan narxlar hozircha amal qilmaydi.',
  'admin.prices.count': 'Kelishilgan narxlar: {count}',
  'admin.prices.empty': 'Bu mijoz bilan hali narx kelishilmagan.',
  'admin.prices.noCustomer': 'Bunday mijoz topilmadi.',
  'admin.prices.more': 'Yana {count} ta narxni ko‘rsatish',
  'admin.prices.add': 'Narx qo‘shish',
  'admin.prices.add.title': 'Yangi narx',
  'admin.prices.search': 'Mahsulot nomi yoki SKU',
  'admin.prices.search.none': 'Bunday mahsulot topilmadi.',
  'admin.prices.search.more': 'Yana {count} ta mahsulot topildi. Nomini aniqroq yozing.',
  'admin.prices.product': 'Mahsulot',
  'admin.prices.product.other': 'Boshqa mahsulot',
  'admin.prices.product.gone': 'Mahsulot topilmadi',
  'admin.prices.product.unread': 'Mahsulotni o‘qib bo‘lmadi',
  'admin.prices.product.reading': 'Mahsulot o‘qilmoqda…',
  'admin.prices.unit': 'Qadoq',
  'admin.prices.price': 'Kelishilgan narx, so‘m',
  'admin.prices.listPrice': 'Ulgurji narx: {price} so‘m',
  'admin.prices.noListPrice': 'Bu qadoqning alohida ulgurji narxi yo‘q',
  'admin.prices.replaces':
    'Bu qadoq uchun {price} so‘m kelishilgan. Saqlasangiz, o‘rniga yangi narx qo‘yiladi.',
  'admin.prices.problem.amount': 'Narxni butun so‘mda, raqam bilan yozing.',
  'admin.prices.problem.tooLow':
    'Narx kamida {least} so‘m bo‘lsin: undan pastida bir dona narxi nolga tushadi.',
  'admin.prices.action.change': 'Narxni o‘zgartirish',
  'admin.prices.action.withdraw': 'Olib tashlash',
  'admin.prices.change.title': 'Narxni o‘zgartirish',
  'admin.prices.withdraw.ask':
    '“{name}” ({unit}) uchun kelishilgan narx olib tashlansinmi? Mijoz ro‘yxatdagi narxni to‘laydi.',
  'admin.prices.saved': 'Narx saqlandi: {name}.',
  'admin.prices.withdrawn': 'Narx olib tashlandi: {name}.',
  'admin.prices.error.UNSUPPORTED_UNIT': 'Bu mahsulotning bu qadoqda alohida narxi yo‘q.',
  'admin.prices.error.INVALID_MONEY': 'Narx juda past: bir dona narxi nolga tushadi.',
  'admin.prices.error.VERSION_CONFLICT':
    'Bu narx orada o‘zgargan. Ro‘yxat yangilandi; qarab, qaytadan urinib ko‘ring.',
  'admin.prices.error.NOT_FOUND': 'Mijoz, mahsulot yoki narx topilmadi. Ro‘yxat yangilandi.',
} as const

type AdminPricesMessages = Record<keyof typeof adminPricesUz, string>

export const adminPricesUzc: AdminPricesMessages = {
  'admin.prices.open': 'Шахсий нархлар',
  'admin.prices.title': 'Шахсий нархлар',
  'admin.prices.lead':
    'Келишилган нарх бўлса, мижоз шу қадоқ учун рўйхатдаги нархни эмас, ўша нархни тўлайди. Бу нархлар мижозга улгуржи нарх берилгандан кейин амал қилади.',
  'admin.prices.notWholesale':
    'Бу мижозга ҳали улгуржи нарх берилмаган: келишилган нархлар ҳозирча амал қилмайди.',
  'admin.prices.count': 'Келишилган нархлар: {count}',
  'admin.prices.empty': 'Бу мижоз билан ҳали нарх келишилмаган.',
  'admin.prices.noCustomer': 'Бундай мижоз топилмади.',
  'admin.prices.more': 'Яна {count} та нархни кўрсатиш',
  'admin.prices.add': 'Нарх қўшиш',
  'admin.prices.add.title': 'Янги нарх',
  'admin.prices.search': 'Маҳсулот номи ёки SKU',
  'admin.prices.search.none': 'Бундай маҳсулот топилмади.',
  'admin.prices.search.more': 'Яна {count} та маҳсулот топилди. Номини аниқроқ ёзинг.',
  'admin.prices.product': 'Маҳсулот',
  'admin.prices.product.other': 'Бошқа маҳсулот',
  'admin.prices.product.gone': 'Маҳсулот топилмади',
  'admin.prices.product.unread': 'Маҳсулотни ўқиб бўлмади',
  'admin.prices.product.reading': 'Маҳсулот ўқилмоқда…',
  'admin.prices.unit': 'Қадоқ',
  'admin.prices.price': 'Келишилган нарх, сўм',
  'admin.prices.listPrice': 'Улгуржи нарх: {price} сўм',
  'admin.prices.noListPrice': 'Бу қадоқнинг алоҳида улгуржи нархи йўқ',
  'admin.prices.replaces':
    'Бу қадоқ учун {price} сўм келишилган. Сақласангиз, ўрнига янги нарх қўйилади.',
  'admin.prices.problem.amount': 'Нархни бутун сўмда, рақам билан ёзинг.',
  'admin.prices.problem.tooLow':
    'Нарх камида {least} сўм бўлсин: ундан пастида бир дона нархи нолга тушади.',
  'admin.prices.action.change': 'Нархни ўзгартириш',
  'admin.prices.action.withdraw': 'Олиб ташлаш',
  'admin.prices.change.title': 'Нархни ўзгартириш',
  'admin.prices.withdraw.ask':
    '“{name}” ({unit}) учун келишилган нарх олиб ташлансинми? Мижоз рўйхатдаги нархни тўлайди.',
  'admin.prices.saved': 'Нарх сақланди: {name}.',
  'admin.prices.withdrawn': 'Нарх олиб ташланди: {name}.',
  'admin.prices.error.UNSUPPORTED_UNIT': 'Бу маҳсулотнинг бу қадоқда алоҳида нархи йўқ.',
  'admin.prices.error.INVALID_MONEY': 'Нарх жуда паст: бир дона нархи нолга тушади.',
  'admin.prices.error.VERSION_CONFLICT':
    'Бу нарх орада ўзгарган. Рўйхат янгиланди; қараб, қайтадан уриниб кўринг.',
  'admin.prices.error.NOT_FOUND': 'Мижоз, маҳсулот ёки нарх топилмади. Рўйхат янгиланди.',
}

export const adminPricesRu: AdminPricesMessages = {
  'admin.prices.open': 'Личные цены',
  'admin.prices.title': 'Личные цены',
  'admin.prices.lead':
    'Если цена согласована, клиент платит за эту упаковку её, а не цену из прайса. Эти цены действуют после того, как клиенту открыты оптовые цены.',
  'admin.prices.notWholesale':
    'Этому клиенту ещё не открыты оптовые цены: согласованные цены пока не действуют.',
  'admin.prices.count': 'Согласованных цен: {count}',
  'admin.prices.empty': 'С этим клиентом цены ещё не согласованы.',
  'admin.prices.noCustomer': 'Такой клиент не найден.',
  'admin.prices.more': 'Показать ещё {count}',
  'admin.prices.add': 'Добавить цену',
  'admin.prices.add.title': 'Новая цена',
  'admin.prices.search': 'Название товара или SKU',
  'admin.prices.search.none': 'Такой товар не найден.',
  'admin.prices.search.more': 'Найдено ещё {count}. Уточните название.',
  'admin.prices.product': 'Товар',
  'admin.prices.product.other': 'Другой товар',
  'admin.prices.product.gone': 'Товар не найден',
  'admin.prices.product.unread': 'Не удалось прочитать товар',
  'admin.prices.product.reading': 'Читаем товар…',
  'admin.prices.unit': 'Упаковка',
  'admin.prices.price': 'Согласованная цена, сум',
  'admin.prices.listPrice': 'Оптовая цена: {price} сум',
  'admin.prices.noListPrice': 'У этой упаковки нет отдельной оптовой цены',
  'admin.prices.replaces':
    'Для этой упаковки согласовано {price} сум. Если сохранить, её заменит новая цена.',
  'admin.prices.problem.amount': 'Введите цену в целых сумах, цифрами.',
  'admin.prices.problem.tooLow':
    'Цена должна быть не меньше {least} сум: иначе цена одной штуки станет нулевой.',
  'admin.prices.action.change': 'Изменить цену',
  'admin.prices.action.withdraw': 'Убрать',
  'admin.prices.change.title': 'Изменить цену',
  'admin.prices.withdraw.ask':
    'Убрать согласованную цену для «{name}» ({unit})? Клиент будет платить по прайсу.',
  'admin.prices.saved': 'Цена сохранена: {name}.',
  'admin.prices.withdrawn': 'Цена убрана: {name}.',
  'admin.prices.error.UNSUPPORTED_UNIT': 'У этого товара нет отдельной цены за такую упаковку.',
  'admin.prices.error.INVALID_MONEY': 'Цена слишком низкая: цена одной штуки станет нулевой.',
  'admin.prices.error.VERSION_CONFLICT':
    'Эта цена тем временем изменилась. Список обновлён; посмотрите и попробуйте снова.',
  'admin.prices.error.NOT_FOUND': 'Клиент, товар или цена не найдены. Список обновлён.',
}

export const adminPricesEn: AdminPricesMessages = {
  'admin.prices.open': 'Personal prices',
  'admin.prices.title': 'Personal prices',
  'admin.prices.lead':
    'Where a price is agreed, the customer pays it for that package instead of the listed price. These prices count once the customer is approved for wholesale prices.',
  'admin.prices.notWholesale':
    'This customer is not approved for wholesale prices yet: agreed prices do not count for now.',
  'admin.prices.count': 'Agreed prices: {count}',
  'admin.prices.empty': 'No price has been agreed with this customer yet.',
  'admin.prices.noCustomer': 'No such customer was found.',
  'admin.prices.more': 'Show {count} more prices',
  'admin.prices.add': 'Add a price',
  'admin.prices.add.title': 'New price',
  'admin.prices.search': 'Product name or SKU',
  'admin.prices.search.none': 'No such product was found.',
  'admin.prices.search.more': '{count} more products were found. Make the name more exact.',
  'admin.prices.product': 'Product',
  'admin.prices.product.other': 'Another product',
  'admin.prices.product.gone': 'Product not found',
  'admin.prices.product.unread': 'The product could not be read',
  'admin.prices.product.reading': 'Reading the product…',
  'admin.prices.unit': 'Package',
  'admin.prices.price': 'Agreed price, UZS',
  'admin.prices.listPrice': 'Wholesale price: {price} UZS',
  'admin.prices.noListPrice': 'This package has no wholesale price of its own',
  'admin.prices.replaces':
    '{price} UZS is agreed for this package. Saving replaces it with the new price.',
  'admin.prices.problem.amount': 'Enter the price in so‘m, as a whole number.',
  'admin.prices.problem.tooLow':
    'The price must be at least {least} UZS: below that a single piece would cost nothing.',
  'admin.prices.action.change': 'Change the price',
  'admin.prices.action.withdraw': 'Withdraw',
  'admin.prices.change.title': 'Change the price',
  'admin.prices.withdraw.ask':
    'Withdraw the price agreed for “{name}” ({unit})? The customer will pay the listed price.',
  'admin.prices.saved': 'Price saved: {name}.',
  'admin.prices.withdrawn': 'Price withdrawn: {name}.',
  'admin.prices.error.UNSUPPORTED_UNIT': 'This product has no price of its own for this package.',
  'admin.prices.error.INVALID_MONEY': 'The price is too low: a single piece would cost nothing.',
  'admin.prices.error.VERSION_CONFLICT':
    'This price has changed meanwhile. The list is up to date; look and try again.',
  'admin.prices.error.NOT_FOUND':
    'The customer, the product or the price was not found. The list is up to date.',
}
