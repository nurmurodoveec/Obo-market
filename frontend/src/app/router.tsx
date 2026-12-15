import { createBrowserRouter } from 'react-router-dom'
import { AccountPage } from '@/features/account/pages/AccountPage'
import { PasswordPage } from '@/features/account/pages/PasswordPage'
import { LoginPage } from '@/features/auth/pages/LoginPage'
import { RegisterPage } from '@/features/auth/pages/RegisterPage'
import { CartPage } from '@/features/cart/pages/CartPage'
import { CheckoutPage } from '@/features/checkout/pages/CheckoutPage'
import { OrderPlacedPage } from '@/features/checkout/pages/OrderPlacedPage'
import { CatalogPage } from '@/features/catalog/pages/CatalogPage'
import { ProductPage } from '@/features/catalog/pages/ProductPage'
import { HomePage } from '@/features/home/HomePage'
import { OrderPage } from '@/features/orders/pages/OrderPage'
import { OrdersPage } from '@/features/orders/pages/OrdersPage'
import { PaymentPage } from '@/features/payment/pages/PaymentPage'
import { AppLayout } from './layout/AppLayout'
import { NotFoundPage } from './NotFoundPage'

export const router = createBrowserRouter([
  {
    element: <AppLayout />,
    children: [
      { path: '/', element: <HomePage /> },
      { path: '/catalog', element: <CatalogPage /> },
      { path: '/product/:id', element: <ProductPage /> },
      { path: '/cart', element: <CartPage /> },
      { path: '/checkout', element: <CheckoutPage /> },
      { path: '/order/placed', element: <OrderPlacedPage /> },
      { path: '/payment/:id', element: <PaymentPage /> },
      { path: '/account', element: <AccountPage /> },
      { path: '/account/password', element: <PasswordPage /> },
      { path: '/account/orders', element: <OrdersPage /> },
      { path: '/account/orders/:id', element: <OrderPage /> },
      { path: '/login', element: <LoginPage /> },
      { path: '/register', element: <RegisterPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
])
