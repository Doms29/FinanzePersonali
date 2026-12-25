import type { CatalogGroup } from './categoryTree'
import file from '../../shared/category-catalog.json'

/** Categorie proposte: lo stesso file è incluso nell'app Android. */
export const CATEGORY_CATALOG = file.groups as CatalogGroup[]
