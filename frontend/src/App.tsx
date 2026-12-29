import { Navigate, Route, Routes } from 'react-router-dom';
import AppShell from './components/AppShell';
import TopBar from './components/TopBar';
import DashboardPage from './pages/DashboardPage';
import DefiningPriorityPage from './pages/DefiningPriorityPage';
import DigitalTypingPage from './pages/DigitalTypingPage';
import ErrorProcessingPage from './pages/ErrorProcessingPage';
import ExportIdmlPage from './pages/ExportIdmlPage';
import FolioCustomizationPage from './pages/FolioCustomizationPage';
import ImportIdmlPage from './pages/ImportIdmlPage';
import JumblingPage from './pages/JumblingPage';
import LoginPage from './pages/LoginPage';
import ManuscriptLogPage from './pages/ManuscriptLogPage';
import ManuscriptQcPage from './pages/ManuscriptQcPage';
import PaperQcPage from './pages/PaperQcPage';
import QuestionQcPage from './pages/QuestionQcPage';
import MasterContentTransferPage from './pages/MasterContentTransferPage';
import MastersPage from './pages/MastersPage';
import PlatformLoginPage from './pages/PlatformLoginPage';
import CompressPdfPage from './pages/CompressPdfPage';
import PreviewManuscriptPage from './pages/PreviewManuscriptPage';
import ReceivingManuscriptPage from './pages/ReceivingManuscriptPage';
import ErrorReportPage from './pages/ErrorReportPage';
import AiUsageReportPage from './pages/AiUsageReportPage';
import ManuscriptStatusReportPage from './pages/ManuscriptStatusReportPage';
import ReportsPage from './pages/ReportsPage';
import SettingsPage from './pages/SettingsPage';
import TenantMasterPage from './pages/TenantMasterPage';
import TransactionLogPage from './pages/TransactionLogPage';
import AdministratorRoute from './routes/AdministratorRoute';
import HomeRoute from './routes/HomeRoute';
import ProtectedRoute from './routes/ProtectedRoute';
import QcLockGate from './components/QcLockGate';
import PlatformProtectedRoute from './routes/PlatformProtectedRoute';
import './App.css';

function App() {
  return (
    <Routes>
      <Route
        path="/login"
        element={
          <main>
            <LoginPage />
          </main>
        }
      />
      <Route
        path="/platform-login"
        element={
          <>
            <TopBar />
            <main>
              <PlatformLoginPage />
            </main>
          </>
        }
      />
      <Route
        path="/"
        element={
          <HomeRoute>
            <AppShell title="Dashboard" subtitle="Overview of your account">
              <DashboardPage />
            </AppShell>
          </HomeRoute>
        }
      />
      <Route
        path="/masters"
        element={
          <ProtectedRoute>
            <AppShell title="Masters" subtitle="Manage masters and rules. Every change is versioned, never deleted.">
              <MastersPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route path="/groups" element={<Navigate to="/masters" replace />} />
      <Route path="/users" element={<Navigate to="/masters" replace />} />
      <Route path="/process-manuscript" element={<Navigate to="/receiving-manuscript" replace />} />
      <Route
        path="/utility/compress-pdf"
        element={
          <ProtectedRoute>
            <AppShell title="Compress PDF" subtitle="Shrink a large scanned PDF so it fits the manuscript upload limit.">
              <CompressPdfPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/receiving-manuscript"
        element={
          <ProtectedRoute>
            <AppShell title="Receiving Manuscript" subtitle="Step 1 of 4 — record a manuscript. Nothing is extracted yet.">
              <ReceivingManuscriptPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/preview-manuscript"
        element={
          <ProtectedRoute>
            <AppShell title="Preview Manuscript" subtitle="Step 2 of 4 — check every page is upright and turn the wrong ones.">
              <PreviewManuscriptPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/defining-priority"
        element={
          <ProtectedRoute>
            <AdministratorRoute>
              <AppShell title="Defining Priority" subtitle="Step 3 of 4 — rank the pending queue for Digital Typing.">
                <DefiningPriorityPage />
              </AppShell>
            </AdministratorRoute>
          </ProtectedRoute>
        }
      />
      <Route
        path="/digital-typing"
        element={
          <ProtectedRoute>
            <AppShell title="Digital Typing" subtitle="Step 4 of 4 — claim the next manuscript and extract its questions.">
              <DigitalTypingPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/error-processing"
        element={
          <ProtectedRoute>
            <AppShell title="Error Processing" subtitle="Run error-check rules against a typed manuscript.">
              <ErrorProcessingPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/master-content-transfer"
        element={
          <ProtectedRoute>
            <AppShell title="Transfer to Master Content" subtitle="Copy a manuscript's current data into the InDesign/Jumbling pipeline's master content table.">
              <MasterContentTransferPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/export-idml"
        element={
          <ProtectedRoute>
            <AppShell title="Export to IDML" subtitle="Generate a real, populated IDML file from a manuscript's transferred master content.">
              <ExportIdmlPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/folio-customization"
        element={
          <ProtectedRoute>
            <AppShell title="Folio & Footer Customization" subtitle="Configure page numbers, series, catch numbers, PTO indicators, odd/even layouts, and reusable footer presets.">
              <FolioCustomizationPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/import-idml"
        element={
          <ProtectedRoute>
            <AppShell title="Import IDML" subtitle="Read back a human-corrected IDML file's real page count, question heights, and placed images.">
              <ImportIdmlPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/jumbling"
        element={
          <ProtectedRoute>
            <AppShell title="Question Jumbling" subtitle="Generate reordered page/question-number sets from a manuscript's corrected IDML.">
              <JumblingPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/manuscript-log"
        element={
          <ProtectedRoute>
            <AppShell title="Manuscript Log" subtitle="Search the history of processed manuscripts.">
              <ManuscriptLogPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/question-qc"
        element={
          <ProtectedRoute>
            <AppShell compact hideableMenu title="Question QC" subtitle="Review each error the error check found, question by question, beside the original.">
              <QcLockGate screen="Question QC">
                <QuestionQcPage />
              </QcLockGate>
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/paper-qc"
        element={
          <ProtectedRoute>
            <AppShell hideableMenu title="Paper QC" subtitle="Is every question there? Add any the extraction missed, then re-check the count.">
              <QcLockGate screen="Paper QC">
                <PaperQcPage />
              </QcLockGate>
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/manuscript-qc"
        element={
          <ProtectedRoute>
            <AppShell title="Manuscript QC" subtitle="Review AI-flagged errors before a manuscript is approved.">
              <ManuscriptQcPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/reports"
        element={
          <ProtectedRoute>
            <AppShell title="Reports" subtitle="Processing and QC performance across all groups.">
              <ReportsPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/reports/manuscript-status"
        element={
          <ProtectedRoute>
            <AppShell title="Manuscript Status" subtitle="Search every manuscript by name, received date, processed date, and who processed it.">
              <ManuscriptStatusReportPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/settings"
        element={
          <ProtectedRoute>
            <AppShell title="Settings" subtitle="Appearance, account and session preferences.">
              <SettingsPage />
            </AppShell>
          </ProtectedRoute>
        }
      />
      <Route
        path="/reports/ai-usage"
        element={
          <ProtectedRoute>
            <AdministratorRoute>
              <AppShell title="AI Usage" subtitle="Tokens the AI calls used and what they cost, in US dollars at list price.">
                <AiUsageReportPage />
              </AppShell>
            </AdministratorRoute>
          </ProtectedRoute>
        }
      />
      <Route
        path="/reports/error-report"
        element={
          <ProtectedRoute>
            <AdministratorRoute>
              <AppShell title="Error Report" subtitle="Every error from each manuscript's latest error check, by program, subject, name and run date.">
                <ErrorReportPage />
              </AppShell>
            </AdministratorRoute>
          </ProtectedRoute>
        }
      />
      <Route
        path="/transaction-log"
        element={
          <ProtectedRoute>
            <AdministratorRoute>
              <AppShell title="Transaction Log" subtitle="Search the history of record changes">
                <TransactionLogPage />
              </AppShell>
            </AdministratorRoute>
          </ProtectedRoute>
        }
      />
      <Route
        path="/platform/tenants"
        element={
          <PlatformProtectedRoute>
            <>
              <TopBar />
              <main>
                <TenantMasterPage />
              </main>
            </>
          </PlatformProtectedRoute>
        }
      />
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}

export default App;
