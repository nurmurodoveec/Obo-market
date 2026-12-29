import { createBrowserRouter } from 'react-router-dom'
import { AccountPage } from '@/features/account/pages/AccountPage'
import { PasswordPage } from '@/features/account/pages/PasswordPage'
import { CategoriesPage } from '@/features/admin/catalog/pages/CategoriesPage'
import { PersonalPricesPage } from '@/features/admin/catalog/pages/PersonalPricesPage'
import { ProductEditPage } from '@/features/admin/catalog/pages/ProductEditPage'
import { ProductImportPage } from '@/features/admin/catalog/pages/ProductImportPage'
import { ProductsPage } from '@/features/admin/catalog/pages/ProductsPage'
import { CustomerProfilePage } from '@/features/admin/customers/pages/CustomerProfilePage'
import { CustomerAccountPage } from '@/features/admin/finance/pages/CustomerAccountPage'
import { FinanceCustomersPage } from '@/features/admin/finance/pages/FinanceCustomersPage'
import { OrderSheetPage } from '@/features/admin/orders/pages/OrderSheetPage'
import { StaffOrderPage } from '@/features/admin/orders/pages/StaffOrderPage'
import { StaffOrdersPage } from '@/features/admin/orders/pages/StaffOrdersPage'
import { AccountsPage } from '@/features/admin/pages/AccountsPage'
import { AdminHomePage } from '@/features/admin/pages/AdminHomePage'
import { AdminLoginPage } from '@/features/admin/pages/AdminLoginPage'
import { AdminPasswordPage } from '@/features/admin/pages/AdminPasswordPage'
import { EmployeesPage } from '@/features/admin/staff/pages/EmployeesPage'
import { HistoryPage } from '@/features/admin/staff/pages/HistoryPage'
import { RolesPage } from '@/features/admin/staff/pages/RolesPage'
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
import { AdminLayout } from './layout/AdminLayout'
import { AppLayout } from './layout/AppLayout'
import { StaffEntryLayout } from './layout/StaffEntryLayout'
import { NotFoundPage } from './NotFoundPage'

export const router = createBrowserRouter([
  // The staff workspace has its own frame; the shop's header and footer do not belong there.
  {
    element: <StaffEntryLayout />,
    children: [
      { path: '/admin/login', element: <AdminLoginPage /> },
      { path: '/admin/password', element: <AdminPasswordPage /> },
    ],
  },
  {
    path: '/admin',
    element: <AdminLayout />,
    children: [
      { index: true, element: <AdminHomePage /> },
      { path: 'orders', element: <StaffOrdersPage /> },
      { path: 'orders/:id', element: <StaffOrderPage /> },
      { path: 'orders/:id/print', element: <OrderSheetPage /> },
      { path: 'finance', element: <FinanceCustomersPage /> },
      { path: 'finance/:customerId', element: <CustomerAccountPage /> },
      { path: 'products', element: <ProductsPage /> },
      { path: 'products/new', element: <ProductEditPage /> },
      { path: 'products/import', element: <ProductImportPage /> },
      { path: 'products/:id', element: <ProductEditPage /> },
      { path: 'categories', element: <CategoriesPage /> },
      { path: 'accounts', element: <AccountsPage /> },
      { path: 'accounts/:customerId/prices', element: <PersonalPricesPage /> },
      { path: 'accounts/:customerId/profile', element: <CustomerProfilePage /> },
      { path: 'employees', element: <EmployeesPage /> },
      { path: 'roles', element: <RolesPage /> },
      { path: 'history/:id', element: <HistoryPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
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
