/**
 * Texts of a customer's profile as the administrator corrects it. `messages.ts` joins them with
 * the rest, and the same completeness test covers all four languages.
 */
export const adminCustomersUz = {
  'admin.customer.open': 'Profil',
  'admin.customer.title': 'Mijoz profili',
  'admin.customer.lead':
    'Mijozning do‘kondagi nomi va tizimga kiradigan telefon raqami. Berilgan buyurtmalardagi aloqa ma’lumoti o‘zgarmaydi.',
  'admin.customer.name': 'Ism yoki do‘kon nomi',
  'admin.customer.phone': 'Telefon raqami',
  'admin.customer.phoneHint': 'Mijoz tizimga shu raqam bilan kiradi.',
  'admin.customer.phoneChanges':
    'Raqam o‘zgarsa, mijoz barcha qurilmalardan chiqariladi va yangi raqam bilan kiradi. Paroli o‘zgarmaydi.',
  'admin.customer.problem.name': 'Ismni yozing.',
  'admin.customer.problem.phone':
    'O‘zbekiston raqamini yozing: to‘qqizta raqam, masalan 90 123 45 67.',
  'admin.customer.unchanged': 'Saqlash uchun ism yoki raqamni o‘zgartiring.',
  'admin.customer.saved': 'Profil saqlandi.',
  'admin.customer.savedSignedOut': 'Profil saqlandi. Mijoz barcha qurilmalardan chiqarildi.',
  'admin.customer.none': 'Bunday mijoz topilmadi.',
  'admin.customer.error.STALE':
    'Profil saqlanmadi: u orada o‘zgargan bo‘lishi mumkin. Hozirgi holati ko‘rsatildi; qarab, qaytadan urinib ko‘ring.',
  'admin.customer.error.UNCHANGED': 'Ism ham, raqam ham o‘zgarmagan.',
  'admin.customer.error.ACCOUNT_CONFLICT': 'Bu raqam boshqa hisobga biriktirilgan.',
  'admin.customer.error.LIMIT':
    'Bu profilni bu yerdan boshqa o‘zgartirib bo‘lmaydi. Tizim mas’uliga murojaat qiling.',
} as const

type AdminCustomersMessages = Record<keyof typeof adminCustomersUz, string>

export const adminCustomersUzc: AdminCustomersMessages = {
  'admin.customer.open': 'Профил',
  'admin.customer.title': 'Мижоз профили',
  'admin.customer.lead':
    'Мижознинг дўкондаги номи ва тизимга кирадиган телефон рақами. Берилган буюртмалардаги алоқа маълумоти ўзгармайди.',
  'admin.customer.name': 'Исм ёки дўкон номи',
  'admin.customer.phone': 'Телефон рақами',
  'admin.customer.phoneHint': 'Мижоз тизимга шу рақам билан киради.',
  'admin.customer.phoneChanges':
    'Рақам ўзгарса, мижоз барча қурилмалардан чиқарилади ва янги рақам билан киради. Пароли ўзгармайди.',
  'admin.customer.problem.name': 'Исмни ёзинг.',
  'admin.customer.problem.phone':
    'Ўзбекистон рақамини ёзинг: тўққизта рақам, масалан 90 123 45 67.',
  'admin.customer.unchanged': 'Сақлаш учун исм ёки рақамни ўзгартиринг.',
  'admin.customer.saved': 'Профил сақланди.',
  'admin.customer.savedSignedOut': 'Профил сақланди. Мижоз барча қурилмалардан чиқарилди.',
  'admin.customer.none': 'Бундай мижоз топилмади.',
  'admin.customer.error.STALE':
    'Профил сақланмади: у орада ўзгарган бўлиши мумкин. Ҳозирги ҳолати кўрсатилди; қараб, қайтадан уриниб кўринг.',
  'admin.customer.error.UNCHANGED': 'Исм ҳам, рақам ҳам ўзгармаган.',
  'admin.customer.error.ACCOUNT_CONFLICT': 'Бу рақам бошқа ҳисобга бириктирилган.',
  'admin.customer.error.LIMIT':
    'Бу профилни бу ердан бошқа ўзгартириб бўлмайди. Тизим масъулига мурожаат қилинг.',
}

export const adminCustomersRu: AdminCustomersMessages = {
  'admin.customer.open': 'Профиль',
  'admin.customer.title': 'Профиль клиента',
  'admin.customer.lead':
    'Название клиента в магазине и номер телефона, с которым он входит. Контакты в уже оформленных заказах не меняются.',
  'admin.customer.name': 'Имя или название магазина',
  'admin.customer.phone': 'Номер телефона',
  'admin.customer.phoneHint': 'С этим номером клиент входит в систему.',
  'admin.customer.phoneChanges':
    'Если номер изменится, клиент выйдет на всех устройствах и будет входить с новым номером. Пароль останется прежним.',
  'admin.customer.problem.name': 'Введите имя.',
  'admin.customer.problem.phone': 'Введите номер Узбекистана: девять цифр, например 90 123 45 67.',
  'admin.customer.unchanged': 'Чтобы сохранить, измените имя или номер.',
  'admin.customer.saved': 'Профиль сохранён.',
  'admin.customer.savedSignedOut': 'Профиль сохранён. Клиент вышел на всех устройствах.',
  'admin.customer.none': 'Такой клиент не найден.',
  'admin.customer.error.STALE':
    'Профиль не сохранён: возможно, он тем временем изменился. Показано текущее состояние; посмотрите и попробуйте снова.',
  'admin.customer.error.UNCHANGED': 'Ни имя, ни номер не изменились.',
  'admin.customer.error.ACCOUNT_CONFLICT': 'Этот номер уже привязан к другому аккаунту.',
  'admin.customer.error.LIMIT':
    'Этот профиль здесь больше нельзя изменить. Обратитесь к ответственному за систему.',
}

export const adminCustomersEn: AdminCustomersMessages = {
  'admin.customer.open': 'Profile',
  'admin.customer.title': 'Customer profile',
  'admin.customer.lead':
    'The name the shop knows the customer by and the phone number they sign in with. Orders already placed keep their contact details.',
  'admin.customer.name': 'Name or shop name',
  'admin.customer.phone': 'Phone number',
  'admin.customer.phoneHint': 'The customer signs in with this number.',
  'admin.customer.phoneChanges':
    'If the number changes, the customer is signed out on every device and signs in with the new number. Their password stays the same.',
  'admin.customer.problem.name': 'Enter the name.',
  'admin.customer.problem.phone':
    'Enter an Uzbekistan number: nine digits, for example 90 123 45 67.',
  'admin.customer.unchanged': 'To save, change the name or the number.',
  'admin.customer.saved': 'Profile saved.',
  'admin.customer.savedSignedOut': 'Profile saved. The customer was signed out on every device.',
  'admin.customer.none': 'No such customer was found.',
  'admin.customer.error.STALE':
    'The profile was not saved: it may have changed meanwhile. It is shown as it is now; look and try again.',
  'admin.customer.error.UNCHANGED': 'Neither the name nor the number has changed.',
  'admin.customer.error.ACCOUNT_CONFLICT': 'This number belongs to another account.',
  'admin.customer.error.LIMIT':
    'This profile can no longer be changed here. Ask whoever looks after the system.',
}
