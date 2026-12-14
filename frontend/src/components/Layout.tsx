import AccountBalanceWallet from '@mui/icons-material/AccountBalanceWallet';
import Assessment from '@mui/icons-material/Assessment';
import Category from '@mui/icons-material/Category';
import FileUpload from '@mui/icons-material/FileUpload';
import Paid from '@mui/icons-material/Paid';
import ReceiptLong from '@mui/icons-material/ReceiptLong';
import {
  AppBar,
  Box,
  Button,
  Drawer,
  List,
  ListItemButton,
  ListItemIcon,
  ListItemText,
  Toolbar,
  Typography,
} from '@mui/material';
import type { ReactNode } from 'react';
import { NavLink, Outlet, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { ThemeToggle } from '../theme';

const DRAWER_WIDTH = 220;

const items: { to: string; label: string; icon: ReactNode }[] = [
  { to: '/transactions', label: 'Операции', icon: <ReceiptLong /> },
  { to: '/import', label: 'Импорт', icon: <FileUpload /> },
  { to: '/accounts', label: 'Счета', icon: <AccountBalanceWallet /> },
  { to: '/categories', label: 'Категории', icon: <Category /> },
  { to: '/budget', label: 'Бюджет', icon: <Paid /> },
  { to: '/report', label: 'Отчёт', icon: <Assessment /> },
];

export default function Layout() {
  const { email, logout } = useAuth();
  const navigate = useNavigate();

  return (
    <Box sx={{ display: 'flex' }}>
      <AppBar position="fixed" sx={{ zIndex: (theme) => theme.zIndex.drawer + 1 }}>
        <Toolbar>
          <Typography variant="h6" sx={{ flexGrow: 1 }}>
            Личные финансы
          </Typography>
          {email && <Typography sx={{ mr: 2 }}>{email}</Typography>}
          <Button
            color="inherit"
            onClick={() => {
              logout();
              navigate('/login');
            }}
          >
            Выйти
          </Button>
          <ThemeToggle />
        </Toolbar>
      </AppBar>
      <Drawer
        variant="permanent"
        sx={{ width: DRAWER_WIDTH, '& .MuiDrawer-paper': { width: DRAWER_WIDTH, boxSizing: 'border-box' } }}
      >
        <Toolbar />
        <List component="nav" aria-label="Основное меню">
          {items.map((item) => (
            <ListItemButton
              key={item.to}
              component={NavLink}
              to={item.to}
              sx={{ '&.active': { bgcolor: 'action.selected' } }}
            >
              <ListItemIcon>{item.icon}</ListItemIcon>
              <ListItemText primary={item.label} />
            </ListItemButton>
          ))}
        </List>
      </Drawer>
      <Box component="main" sx={{ flexGrow: 1, p: 3, minWidth: 0 }}>
        <Toolbar />
        <Outlet />
      </Box>
    </Box>
  );
}
