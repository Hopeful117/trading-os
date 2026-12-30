import { Routes } from '@angular/router';
import { Dashboard } from './features/dashboard/pages/dashboard/dashboard';
import { Accounts } from './features/accounts/pages/accounts/accounts';
import { LoginComponent } from './features/auth/components/login/login';
import { authGuard } from './core/guards/auth.guard';
import { guestGuard } from './core/guards/guest.guard';
import { RegisterComponent } from './features/auth/components/register/register';
import { HomeComponent } from './features/home/home';
import { ErrorPage } from './features/errors/errors';
import { Markets } from './features/markets/markets';
import { MarketComparisonPage } from './features/market-comparison/market-comparison';
import { IdeasPage } from './features/ideas/ideas';
import { WatchedMarketsPage } from './features/watched-markets/watched-markets';
import { MarketDetail } from './features/markets/markets-details/markets-details';
import { Opportunities } from './features/opportunities/opportunities';
import { OpportunityDetail } from './features/opportunities/opportunity-details/opportunity-details';
import { PlanPage } from './features/trade-planning/plan-page/plan-page';
import { Positions } from './features/positions/pages/positions/positions';
import { PositionIntelligence } from './features/positions/pages/position-intelligence/position-intelligence';
import { TradeReviewPage } from './features/trade-review/trade-review';
import { ExecutionHistory } from './features/executions/pages/execution-history/execution-history';
import { DecisionWorkspace } from './features/decision-workspace/decision-workspace';
import { ManualTradePage } from './features/trade-planning/manual-trade-page/manual-trade-page';
import { ChallengeDashboard } from './features/challenges/pages/challenge-dashboard/challenge-dashboard';
import { EconomicContext } from './features/economic-context/economic-context';
import { FinancialNews } from './features/financial-news/financial-news';
import { ResearchOverview } from './features/research/research-overview';
import { Agents } from './features/agents/pages/agents/agents';
import { ApprovalPage } from './features/trade-planning/approval-page/approval-page';
import { ExecutionAuthorizationPage } from './features/trade-planning/execution-authorization-page/execution-authorization-page';

export const routes: Routes = [
  {
    path: '',
    component: HomeComponent,
  },

  {
    path: 'dashboard',
    component: Dashboard,
    canActivate: [authGuard],
  },

  {
    path: 'accounts',
    component: Accounts,
    canActivate: [authGuard],
  },
  {
    path: 'agents',
    component: Agents,
    canActivate: [authGuard],
  },
  {
    path: 'challenges',
    component: ChallengeDashboard,
    canActivate: [authGuard],
  },

  {
    path: 'login',
    component: LoginComponent,
    canActivate: [guestGuard],
  },
  {
    path: 'register',
    component: RegisterComponent,
    canActivate: [guestGuard],
  },
  {
    path: 'error',
    component: ErrorPage,
  },
  {
    path: 'markets',
    component: Markets,
    canActivate: [authGuard],
  },
  {
    path: 'market-comparison',
    component: MarketComparisonPage,
    canActivate: [authGuard],
  },
  {
    path: 'ideas',
    component: IdeasPage,
    canActivate: [authGuard],
  },
  {
    path: 'watched-markets',
    component: WatchedMarketsPage,
    canActivate: [authGuard],
  },
  {
    path: 'decision-workspace',
    component: DecisionWorkspace,
    canActivate: [authGuard],
  },
  {
    path: 'markets/:marketId',
    component: MarketDetail,
    canActivate: [authGuard],
  },
  {
    path: 'opportunities',
    component: Opportunities,
    canActivate: [authGuard],
  },
  {
    path: 'opportunities/:opportunityId',
    component: OpportunityDetail,
    canActivate: [authGuard],
  },
  {
    path: 'trade-planning/manual',
    component: ManualTradePage,
    canActivate: [authGuard],
  },
  {
    path: 'trade-planning/plans/:planId/versions/:version',
    component: PlanPage,
    canActivate: [authGuard],
  },
  {
    path: 'trade-plan-approvals/:challengeId',
    component: ApprovalPage,
    canActivate: [authGuard],
  },
  {
    path: 'execution-authorizations/:authorizationId',
    component: ExecutionAuthorizationPage,
    canActivate: [authGuard],
  },
  {
    path: 'positions',
    component: Positions,
    canActivate: [authGuard],
  },
  {
    path: 'positions/intelligence',
    component: PositionIntelligence,
    canActivate: [authGuard],
  },
  {
    path: 'trade-review',
    component: TradeReviewPage,
    canActivate: [authGuard],
  },
  {
    path: 'analytics',
    component: ExecutionHistory,
    canActivate: [authGuard],
  },
  {
    path: 'economic-context',
    component: EconomicContext,
    canActivate: [authGuard],
  },
  {
    path: 'financial-news',
    component: FinancialNews,
    canActivate: [authGuard],
  },
  {
    path: 'research',
    component: ResearchOverview,
    canActivate: [authGuard],
  },
];
