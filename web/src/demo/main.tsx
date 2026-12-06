import { createRoot } from 'react-dom/client';
import { ConsoleView } from '../components/ConsoleView';
import { useDemoConsole } from './useDemoConsole';
import '../styles.css';

function DemoApp() {
  return <ConsoleView api={useDemoConsole()} demo initialSelection={['demo-light-1']} />;
}

createRoot(document.getElementById('root')!).render(<DemoApp />);
