import type { Lang } from '@/shared/i18n/messages'
import type { Season } from './season'

export type SeasonTextKey = 'eyebrow' | 'lead' | 'accent' | 'tail' | 'text' | 'cta' | 'pick'

/** Seasonal headline and call to action. The accent word is always the second headline line. */
export const SEASON_COPY: Record<Season, Record<SeasonTextKey, Record<Lang, string>>> = {
  newyear: {
    eyebrow: {
      ru: 'Зимний сезон · Новый год',
      uz: 'Qish mavsumi · Yangi yil',
      en: 'Winter season · New Year',
      uzc: 'Қиш мавсуми · Янги йил',
    },
    lead: { ru: 'Новый год', uz: 'Yangi yil', en: 'New Year,', uzc: 'Янги йил' },
    accent: { ru: 'сладко', uz: 'shirin', en: 'sweet', uzc: 'ширин' },
    tail: { ru: 'начнём', uz: 'boshlansin', en: 'from day one', uzc: 'бошлансин' },
    text: {
      ru: 'Сладости для подарков, утренников и праздничного стола — коробкой, блоком или поштучно.',
      uz: 'Sovg‘alar, ertaliklar va bayram dasturxoni uchun shirinliklar — quti, blok yoki dona bilan.',
      en: 'Sweets for gifts, school parties and the holiday table — by the box, block or piece.',
      uzc: 'Совғалар, эрталиклар ва байрам дастурхони учун ширинликлар — қути, блок ёки дона билан.',
    },
    cta: {
      ru: 'К празднику',
      uz: 'Bayramga tanlash',
      en: 'Shop for the holiday',
      uzc: 'Байрамга танлаш',
    },
    pick: {
      ru: 'Новогодние подарки',
      uz: 'Yangi yil sovg‘alari',
      en: 'New Year gifts',
      uzc: 'Янги йил совғалари',
    },
  },
  winter: {
    eyebrow: { ru: 'Зимний сезон', uz: 'Qish mavsumi', en: 'Winter season', uzc: 'Қиш мавсуми' },
    lead: { ru: 'Пусть зима', uz: 'Qish kunlari', en: 'Keep winter', uzc: 'Қиш кунлари' },
    accent: { ru: 'сладко', uz: 'shirin', en: 'sweet', uzc: 'ширин' },
    tail: { ru: 'согревает', uz: 'o‘tsin', en: 'and warm', uzc: 'ўтсин' },
    text: {
      ru: 'Пополните витрину тем, что берут каждый день, — коробкой, блоком или поштучно.',
      uz: 'Peshtaxtani har kuni so‘raladigan shirinliklar bilan to‘ldiring — quti, blok yoki dona bilan.',
      en: 'Restock the sweets people ask for every day — by the box, block or piece.',
      uzc: 'Пештахтани ҳар куни сўраладиган ширинликлар билан тўлдиринг — қути, блок ёки дона билан.',
    },
    cta: {
      ru: 'Выбрать товары',
      uz: 'Mahsulot tanlash',
      en: 'Choose products',
      uzc: 'Маҳсулот танлаш',
    },
    pick: { ru: 'Зимний выбор', uz: 'Qish tanlovi', en: 'Winter picks', uzc: 'Қиш танлови' },
  },
  spring: {
    eyebrow: {
      ru: 'Весенний сезон · Навруз',
      uz: 'Bahor mavsumi · Navro‘z',
      en: 'Spring season · Navruz',
      uzc: 'Баҳор мавсуми · Наврўз',
    },
    lead: { ru: 'К Наврузу —', uz: 'Navro‘zga', en: 'For Navruz,', uzc: 'Наврўзга' },
    accent: { ru: 'сладкий', uz: 'shirin', en: 'sweet', uzc: 'ширин' },
    tail: { ru: 'дастархан', uz: 'dasturxon', en: 'and bright', uzc: 'дастурхон' },
    text: {
      ru: 'Яркие ассорти для гостей, праздников и свадебных столов.',
      uz: 'Mehmonlar, hayit va to‘y dasturxonlari uchun rang-barang assortilar.',
      en: 'Bright assortments for guests, holidays and wedding tables.',
      uzc: 'Меҳмонлар, ҳайит ва тўй дастурхонлари учун ранг-баранг ассортилар.',
    },
    cta: {
      ru: 'К Наврузу',
      uz: 'Navro‘zga tanlash',
      en: 'Shop for Navruz',
      uzc: 'Наврўзга танлаш',
    },
    pick: {
      ru: 'Дастархан к Наврузу',
      uz: 'Navro‘z dasturxoni',
      en: 'Navruz table',
      uzc: 'Наврўз дастурхони',
    },
  },
  summer: {
    eyebrow: {
      ru: 'Летний сезон · Каникулы',
      uz: 'Yoz mavsumi · Ta’til',
      en: 'Summer season · Holidays',
      uzc: 'Ёз мавсуми · Таътил',
    },
    lead: { ru: 'Самые', uz: 'Yozning eng', en: 'Summer’s', uzc: 'Ёзнинг энг' },
    accent: { ru: 'сладкие', uz: 'shirin', en: 'sweetest', uzc: 'ширин' },
    tail: { ru: 'дни лета', uz: 'kunlari', en: 'days', uzc: 'кунлари' },
    text: {
      ru: 'Лёгкие сладости для каникул, прогулок и детских праздников.',
      uz: 'Ta’til, sayr va bolalar bayramlari uchun yengil shirinliklar.',
      en: 'Light sweets for holidays, outings and children’s parties.',
      uzc: 'Таътил, сайр ва болалар байрамлари учун енгил ширинликлар.',
    },
    cta: { ru: 'Летний выбор', uz: 'Yozga tanlash', en: 'Shop for summer', uzc: 'Ёзга танлаш' },
    pick: { ru: 'Вкусы лета', uz: 'Yoz ta’mlari', en: 'Tastes of summer', uzc: 'Ёз таъмлари' },
  },
  autumn: {
    eyebrow: {
      ru: 'Осенний сезон · Школа и свадьбы',
      uz: 'Kuz mavsumi · Maktab va to‘ylar',
      en: 'Autumn season · School and weddings',
      uzc: 'Куз мавсуми · Мактаб ва тўйлар',
    },
    lead: { ru: 'Осенью —', uz: 'Kuz keldi —', en: 'Autumn is for', uzc: 'Куз келди —' },
    accent: { ru: 'сладкие', uz: 'shirin', en: 'sweet', uzc: 'ширин' },
    tail: { ru: 'запасы', uz: 'zaxira vaqti', en: 'stocking up', uzc: 'захира вақти' },
    text: {
      ru: 'Заполните витрину к учебному году, школьным буфетам и осенним свадьбам.',
      uz: 'Yangi o‘quv yili, maktab bufeti va kuzgi to‘ylar uchun peshtaxtani oldindan to‘ldiring.',
      en: 'Fill the shelves for the school year, canteens and autumn weddings.',
      uzc: 'Янги ўқув йили, мактаб буфети ва кузги тўйлар учун пештахтани олдиндан тўлдиринг.',
    },
    cta: { ru: 'Осенний выбор', uz: 'Kuzga tanlash', en: 'Shop for autumn', uzc: 'Кузга танлаш' },
    pick: { ru: 'Осенний запас', uz: 'Kuz zaxirasi', en: 'Autumn stock', uzc: 'Куз захираси' },
  },
}
