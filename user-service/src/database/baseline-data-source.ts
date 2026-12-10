import dataSource from './data-source.js';
import { InitialSchema1793244162991 } from './migrations/1793244162991-InitialSchema.js';

// Solo registra el esquema anterior a las migraciones en bases ya verificadas.
export default dataSource.setOptions({ migrations: [InitialSchema1793244162991] });
