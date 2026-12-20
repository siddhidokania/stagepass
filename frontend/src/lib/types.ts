export type SeatTier = "VIP" | "GOLD" | "SILVER";
export type LiveSeatStatus = "AVAILABLE" | "HELD" | "BOOKED";
export type BookingStatus = "CONFIRMED" | "CANCELLED";
export type EventCategory = "MUSIC" | "COMEDY" | "THEATRE" | "SPORTS" | "WORKSHOP";
export type EventSort = "date" | "price" | "popular";
export type DiscountType = "PERCENT" | "FLAT";

export interface EventSummary {
  id: string;
  title: string;
  venue: string;
  city: string;
  category: EventCategory;
  eventDate: string;
  description?: string;
  bannerGradient?: string;
  totalSeats: number;
  availableSeats: number;
  heldSeats: number;
  bookedSeats: number;
  startingPrice: number;
  /** How many accounts saved this event. */
  interestedCount: number;
}

/** Filters for the event list. Every field is optional; leave it out to not filter on it. */
export interface EventFilters {
  city?: string;
  category?: EventCategory;
  q?: string;
  /** ISO-8601 instants. */
  from?: string;
  to?: string;
  maxPrice?: number;
  sort?: EventSort;
}

export interface FilterOption {
  value: string;
  label: string;
  count: number;
}

export interface FilterOptions {
  cities: FilterOption[];
  categories: FilterOption[];
}

export interface Coupon {
  code: string;
  description: string;
  discountType: DiscountType;
  discountValue: number;
  maxDiscount?: number;
  minOrderAmount: number;
  firstBookingOnly: boolean;
  validUntil: string;
  usesLeft?: number;
}

export interface CouponPreview {
  code: string;
  description: string;
  subtotal: number;
  discount: number;
  total: number;
}

export interface SeatView {
  id: string;
  rowLabel: string;
  seatNumber: number;
  tier: SeatTier;
  price: number;
  status: LiveSeatStatus;
  heldByYou: boolean;
  expiresAt?: string;
}

export interface EventSeatMap {
  event: EventSummary;
  seats: SeatView[];
  holdTtlSeconds: number;
  serverTime: string;
}

export interface SeatHoldResponse {
  heldSeatIds: string[];
  expiresInSeconds: number;
  expiresAt: string;
}

export interface SeatReleaseResponse {
  releasedSeatIds: string[];
  notHeldBySessionSeatIds: string[];
}

export interface SeatStatusUpdate {
  seatId: string;
  status: LiveSeatStatus;
  expiresAt?: string;
}

export interface SeatUpdateMessage {
  eventId: string;
  updates: SeatStatusUpdate[];
  timestamp: string;
}

export interface BookedSeat {
  id: string;
  rowLabel: string;
  seatNumber: number;
  tier: SeatTier;
  price: number;
}

export interface BookingResponse {
  bookingId: string;
  bookingReference: string;
  status: BookingStatus;
  eventId: string;
  eventTitle: string;
  venue: string;
  eventDate: string;
  bannerGradient?: string;
  seats: BookedSeat[];
  /** Seat prices added up, before any discount. */
  subtotalAmount: number;
  discountAmount: number;
  couponCode?: string;
  /** What was actually paid. */
  totalAmount: number;
  currency: string;
  userName: string;
  userEmail: string;
  createdAt: string;
  cancelledAt?: string;
  cancellable: boolean;
}

export interface ConfirmBookingRequest {
  eventId: string;
  seatIds: string[];
  sessionId: string;
  couponCode?: string;
}

export interface UserProfile {
  id: string;
  fullName: string;
  email: string;
  phone?: string;
  memberSince: string;
}

export interface AuthResponse {
  token: string;
  tokenType: string;
  expiresAt: string;
  user: UserProfile;
}

export interface SignupRequest {
  fullName: string;
  email: string;
  password: string;
  phone?: string;
}

export interface ApiErrorBody {
  timestamp?: string;
  status: number;
  error?: string;
  message: string;
  path?: string;
  details?: Record<string, unknown>;
  fieldErrors?: string[];
}
